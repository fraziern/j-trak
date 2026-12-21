package dev.jtrack.core.track

import dev.jtrack.core.detect.Box
import dev.jtrack.core.detect.Detection
import dev.jtrack.core.util.Ema

/**
 * From frames and measurements to peaks: the tracker and the peak detector, what they are fed (kept to the tracking
 * zone), how far the rings are off, and the track log of it all. Port of `TrackingPipeline` in `trackingPipeline.ts`.
 * Pure: no clock; times are media seconds, positions unmirrored video pixels.
 *
 * [adjustTrackerOptions] is where the web app's partial `trackerOptions` overrides go: it gets the options for the
 * frame size ([trackerOptionsForFrame]) and returns the ones to use.
 */
class TrackingPipeline(
    expectedBalls: Int,
    private val adjustTrackerOptions: (TrackManagerOptions) -> TrackManagerOptions = { it },
    private val zone: () -> Box?,
) {
    /** What the tracker saw and decided, for the Save track log button. */
    val log = TrackLogWriter()

    /** Detector boxes and color blobs kept from the tracker for being outside the zone. */
    var zoneDroppedBoxes = 0
        private set
    var zoneDroppedBlobs = 0
        private set

    /** Share of the color searches that found their ball, and the worker's ms per search. */
    val roiHitRate = Ema(0.1)
    val roiWorkerMs = Ema(0.1)

    private var expected = expectedBalls
    private var manager = newTracker(TrackManagerOptions(expectedBalls = expectedBalls))
    private var peaks = PeakDetector(onRejected = { log.peakRejected(it) }, isTooLow = { boxPeaks.trailTooLow(it) })
    private var boxPeaks = BoxPeakFinder(onAdded = { log.peakFromBoxes(it) }, onTooLow = { log.peakTooLow(it) })
    private var ringErrorMeter = LiveErrorMeter(RING_FAR_PX_AT_ZERO)
    private var heightPx = 0.0

    /** What the tracker knows, to read only. */
    val tracker: TrackManager get() = manager

    /** How far the rings drawn were from the detector's balls, a few frames later. */
    val ringError: LiveErrorMeter get() = ringErrorMeter

    /** The frame on screen: the last one given to [frame]. */
    var frameSec = 0.0
        private set

    /** The height of the frames the tracker is set up for, 0 before the first. */
    val frameHeightPx: Double get() = heightPx

    fun setExpectedBalls(balls: Int) {
        expected = balls
        manager.setExpectedBalls(balls)
    }

    /** A new frame is on screen: moves the tracks to it and returns the peaks found. */
    fun frame(
        tSec: Double,
        frameHeightPx: Double,
    ): List<Peak> {
        if (frameHeightPx > 0 && frameHeightPx != heightPx) resize(frameHeightPx)
        frameSec = tSec
        manager.advance(tSec)
        val tracks = manager.tracks
        log.frame(tSec, tracks)
        val rings = tracks.filter { it.status == TrackStatus.ACTIVE }.map { RingPosition(it.xPx, it.yPx) }
        ringErrorMeter.record(tSec, rings)
        val g = manager.gravityPxPerS2
        return boxPeaks.update(tSec, peaks.update(tSec, tracks, g), tracks, g)
    }

    /** The detector's balls in the frame at [tSec], which may be a few frames ago. */
    fun detections(
        tSec: Double,
        detections: List<Detection>,
    ) {
        val balls = detectionsInZone(zoneNow(), detections)
        zoneDroppedBoxes += detections.size - balls.size
        manager.ingest(tSec, balls)
        boxPeaks.detections(tSec, balls)
        log.detections(frameSec, tSec, detections)
        ringErrorMeter.compare(
            tSec,
            balls.map { RingPosition((it.box.x1 + it.box.x2) / 2, (it.box.y1 + it.box.y2) / 2) },
        )
    }

    /** The regions of the frame on screen the color search should look at. */
    fun roiRequests(): List<RoiRegion> = manager.roiRequests()

    /** The color search's answer for the frame at [tSec]. */
    fun blobs(
        tSec: Double,
        results: List<RoiResult>,
        workerMs: Double,
    ) {
        val zone = zoneNow()
        for ((id, blob) in results) {
            log.blob(frameSec, tSec, id, blob)
            if (blob == null) continue
            if (zone != null && !inZone(zone, blob.xPx, blob.yPx)) {
                zoneDroppedBlobs++
            } else {
                manager.applyBlob(id, blob.xPx, blob.yPx, tSec)
            }
        }
        if (results.isNotEmpty()) roiHitRate.add(results.count { it.blob != null }.toDouble() / results.size)
        roiWorkerMs.add(workerMs)
    }

    /** The frame at [tSec] comes after a seek or a loop: forgets the tracks, keeps the gravity. */
    fun discontinuity(tSec: Double) {
        forget()
        zoneDroppedBoxes = 0
        zoneDroppedBlobs = 0
        log.note(tSec, "discontinuity")
    }

    /** Another source is coming, with another camera setup. The log is kept until it is cleared. */
    fun reset() {
        forget()
        manager.resetGravity()
        roiHitRate.reset()
        roiWorkerMs.reset()
    }

    /** Puts a note in the log at the frame on screen. */
    fun note(what: String) {
        log.note(frameSec, what)
    }

    /** The track log so far as JSON, ready to be saved; [meta]'s height and options are filled in here. */
    fun savedLogJson(meta: TrackLogMeta): String {
        zoneNow() // a replay needs the zone, also when nothing was measured since it changed
        val options = if (heightPx > 0) trackerOptionsJson(frameOptions(heightPx)) else "{}"
        return log.toJson(meta.copy(heightPx = heightPx.toInt(), optionsJson = options))
    }

    /** The zone to filter with, noted in the log when it changes. */
    private fun zoneNow(): Box? {
        val z = zone()
        log.zone(frameSec, z)
        return z
    }

    private fun forget() {
        manager.reset()
        peaks.reset()
        boxPeaks.reset()
        ringErrorMeter.reset()
    }

    private fun frameOptions(heightPx: Double): TrackManagerOptions =
        adjustTrackerOptions(
            // The rise seed is the app's own (Android only), so it is added here, not in trackerOptionsForFrame.
            trackerOptionsForFrame(heightPx).copy(expectedBalls = expected, riseSeed = riseSeedOptionsForFrame(heightPx)),
        )

    /** Frames of another size: pixel gates and gravity scale with the frame. */
    private fun resize(newHeightPx: Double) {
        heightPx = newHeightPx
        ringErrorMeter =
            LiveErrorMeter(
                RING_FAR_FRACTION * newHeightPx,
                LiveErrorOptions(maxPairPx = RING_PAIR_FRACTION * newHeightPx),
            )
        peaks =
            PeakDetector(
                peakOptionsForFrame(newHeightPx),
                onRejected = { log.peakRejected(it) },
                isTooLow = { boxPeaks.trailTooLow(it) },
            )
        boxPeaks =
            BoxPeakFinder(
                boxPeakOptionsForFrame(newHeightPx),
                onAdded = { log.peakFromBoxes(it) },
                onTooLow = { log.peakTooLow(it) },
            )
        manager = newTracker(frameOptions(newHeightPx).copy(firstId = manager.nextTrackId))
    }

    private fun newTracker(options: TrackManagerOptions): TrackManager {
        val logged = options.copy(onEvent = { log.event(it) })
        return TrackManager(logged)
    }

    private companion object {
        const val RING_FAR_PX_AT_ZERO = 50.0
        const val RING_FAR_FRACTION = 0.05
        const val RING_PAIR_FRACTION = 0.15
    }
}
