package dev.jtrack.core.track

import dev.jtrack.core.detect.Box
import dev.jtrack.core.detect.Detection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val H = 720.0
private const val G = 10 * H
private const val BLUE = 2

/** The phone's detector: a result about every 0.1 s for this ball, 50 ms after its frame. */
private const val LAG_SEC = 0.05

/** Leaves the hand at y 650 at 0.65 s, apex 0.35 s later (y 209) at [APEX_SEC]. */
private const val APEX_SEC = 1.0
private const val APEX_Y = 650 - 0.5 * G * 0.35 * 0.35

private fun ballY(tSec: Double) = APEX_Y + 0.5 * G * (tSec - APEX_SEC) * (tSec - APEX_SEC)

private fun ballX(tSec: Double) = 300 + 200 * (tSec - APEX_SEC)

private fun box(
    xPx: Double,
    yPx: Double,
    score: Double = 0.6,
) = Detection(Box(xPx - 18, yPx - 18, xPx + 18, yPx + 18), score, BLUE)

class RiseSeedTest {
    private val opt = riseSeedOptionsForFrame(H)

    private fun seedBox(tSec: Double) = SeedBox(tSec, ballX(tSec), ballY(tSec), 36.0)

    @Test
    fun fitsARisingBallAndGivesItsVelocity() {
        val boxes = listOf(0.68, 0.78, 0.88).map { seedBox(it) }
        val fit = checkNotNull(fitRise(boxes, boxes.last(), G, opt))
        assertEquals(APEX_SEC, fit.apexSec, 1e-6)
        assertEquals(200.0, fit.vxPxPerS, 1e-6)
        assertEquals(G * (0.88 - APEX_SEC), fit.vyPxPerS, 1e-6)
        assertEquals(ballY(0.88), fit.yPx, 1e-6)
        assertEquals(3, fit.boxes.size)
    }

    @Test
    fun leavesOutTheHandBeforeTheThrow() {
        val hand = SeedBox(0.6, 280.0, 655.0, 36.0)
        val boxes = listOf(hand) + listOf(0.68, 0.78, 0.88).map { seedBox(it) }
        val fit = fitRise(boxes, boxes.last(), G, opt)
        assertEquals(3, fit?.boxes?.size)
    }

    @Test
    fun aFallingBallTwoBoxesOrABallMovedByAHandAreNoRise() {
        val falling = listOf(1.05, 1.15, 1.25).map { seedBox(it) }
        assertNull(fitRise(falling, falling.last(), G, opt))
        val two = listOf(0.78, 0.88).map { seedBox(it) }
        assertNull(fitRise(two, two.last(), G, opt))
        // Rising at a steady speed: no gravity in it.
        val carried = listOf(0.0, 0.1, 0.2).map { SeedBox(it, 300.0, 650 - 600 * it, 36.0) }
        assertNull(fitRise(carried, carried.last(), G, opt))
    }

    /**
     * Plays 60 fps frames from [fromSec] to [toSec]: each frame advances the tracker and the peak detector, and the
     * boxes of [boxesAt] (frame time to detections) arrive [LAG_SEC] after their frame.
     */
    private fun play(
        mgr: TrackManager,
        boxesAt: Map<Double, List<Detection>>,
        fromSec: Double,
        toSec: Double,
        peaks: PeakDetector = PeakDetector(peakOptionsForFrame(H)),
    ): List<Peak> {
        val out = mutableListOf<Peak>()
        val pending = boxesAt.toSortedMap()
        var i = (fromSec * 60).toInt()
        while (i / 60.0 <= toSec) {
            val t = i / 60.0
            mgr.advance(t)
            while (pending.isNotEmpty() && pending.firstKey() + LAG_SEC <= t + 1e-9) {
                val k = pending.firstKey()
                mgr.ingest(k, pending.remove(k)!!)
            }
            out.addAll(peaks.update(t, mgr.tracks, mgr.gravityPxPerS2))
            i++
        }
        return out
    }

    /** A blue ball seen about every 0.1 s with scores below the birth score, from the hand to past its apex. */
    private val sparseThrow = listOf(0.68, 0.78, 0.88, 0.98, 1.08, 1.18).associateWith { listOf(box(ballX(it), ballY(it))) }

    private fun manager(seed: Boolean) =
        TrackManager(trackerOptionsForFrame(H).copy(riseSeed = if (seed) opt else null, learnGravity = false))

    @Test
    fun withoutTheSeedWeakSparseBoxesGiveNoPeak() {
        assertEquals(emptyList<Peak>(), play(manager(false), sparseThrow, 0.6, 1.4))
    }

    @Test
    fun theSeedConfirmsATrackOnTheRiseAndTheTrailReportsTheApexOnTime() {
        val events = mutableListOf<TrackEvent>()
        val mgr =
            TrackManager(
                trackerOptionsForFrame(H).copy(riseSeed = opt, learnGravity = false, onEvent = { events.add(it) }),
            )
        val peaks = play(mgr, sparseThrow, 0.6, 1.4)
        assertEquals(1, peaks.size)
        assertEquals(APEX_SEC, peaks[0].tSec, 0.01)
        assertEquals(APEX_Y, peaks[0].yPx, 5.0)
        assertTrue("reported ${peaks[0].detectedSec - APEX_SEC} s after the apex", peaks[0].detectedSec - APEX_SEC < 0.04)
        val seed = events.filterIsInstance<TrackEvent.RiseSeed>().single()
        assertTrue(seed.newTrack)
        assertEquals(BLUE, seed.classId)
        assertEquals(3, seed.boxes)
    }

    @Test
    fun theSeedMovesTheColorsLostTrackAndKeepsItsId() {
        val mgr = manager(true)
        // The blue ball rests in a hand at (900, 650), then is thrown from elsewhere unseen.
        val held = (0..20).associate { it * 0.03 to listOf(box(900.0, 650.0, 0.9)) }
        play(mgr, held, 0.0, 0.62)
        val id = mgr.tracks.single { it.id > 0 }.id
        val peaks = play(mgr, sparseThrow, 0.63, 1.4)
        assertEquals(1, peaks.size)
        assertEquals(id, peaks[0].trackId)
        assertEquals(1, mgr.tracks.count { it.id > 0 })
    }

    @Test
    fun noNewTrackWhenEveryBallIsAccountedFor() {
        val mgr = TrackManager(trackerOptionsForFrame(H).copy(riseSeed = opt, learnGravity = false, expectedBalls = 1))
        // A red ball (class 0) is tracked; a blue one may not be added.
        val red = (0..40).associate { it * 0.03 to listOf(Detection(Box(882.0, 632.0, 918.0, 668.0), 0.9, 0)) }
        val both = (red.keys + sparseThrow.keys).associateWith { (red[it] ?: emptyList()) + (sparseThrow[it] ?: emptyList()) }
        play(mgr, both, 0.0, 1.4)
        assertEquals(listOf(0), mgr.tracks.filter { it.id > 0 }.map { it.classId })
    }
}

/** The peak detector's `isTooLow` hook (Android only). */
class PeakDetectorTooLowTest {
    private fun point(
        tSec: Double,
        yPx: Double,
        gap: Boolean = false,
    ) = TrailPoint(tSec, 500 + 100 * tSec, yPx, gap)

    /** A hand's arc with its apex low (y 560 at 0.15 s), then, from a gap, the throw (apex y 300 at 0.42 s). */
    private fun trailUpTo(tSec: Double): List<TrailPoint> =
        (0..(tSec * 60).toInt()).map { i ->
            val t = i / 60.0
            if (t < 0.3) {
                point(t, 641 - 1080 * t + 3600 * t * t)
            } else {
                val u = t - 0.3
                point(t, 352 - 864 * u + 3600 * u * u, gap = i == 18)
            }
        }

    private fun run(detector: PeakDetector): List<Peak> =
        (0..36).flatMap { i ->
            val t = i / 60.0
            val trail = trailUpTo(t)
            val track =
                Track(
                    id = 1,
                    status = TrackStatus.ACTIVE,
                    classId = BLUE,
                    xPx = trail.last().xPx,
                    yPx = trail.last().yPx,
                    vxPxPerS = 0.0,
                    vyPxPerS = 0.0,
                    color = null,
                    sinceRestart = 10,
                    hits = 10,
                    missedRounds = 0,
                    coastSec = 0.0,
                    lastRisingSec = Double.POSITIVE_INFINITY,
                    trail = trail,
                    sizePx = 0.0,
                )
            detector.update(t, listOf(track), G)
        }

    private val opts = PeakDetectorOptions(minSamples = 4)

    @Test
    fun withoutTheHookTheLowApexTakesTheThrow() {
        val rejected = mutableListOf<PeakRejection>()
        val peaks = run(PeakDetector(opts, onRejected = { rejected.add(it) }))
        assertEquals(listOf(560.0), peaks.map { Math.round(it.yPx).toDouble() })
        assertTrue(rejected.any { it.reason == PeakRejectReason.TOO_SOON })
    }

    @Test
    fun aLowApexIsSkippedAndTheThrowsApexIsReported() {
        val rejected = mutableListOf<PeakRejection>()
        val peaks = run(PeakDetector(opts, onRejected = { rejected.add(it) }, isTooLow = { it > 450 }))
        assertEquals(1, peaks.size)
        assertEquals(0.42, peaks[0].tSec, 0.005)
        assertEquals(300.0, peaks[0].yPx, 1.0)
        assertEquals(1, rejected.count { it.reason == PeakRejectReason.TOO_LOW })
    }
}
