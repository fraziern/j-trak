package dev.jtrack.core.detect

import dev.jtrack.core.util.Ema
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The cadence never spaces detections wider than this many frames (a slow device still tracks). */
const val MAX_EVERY_FRAMES = 8

/** Frame gaps longer than this are pauses or seeks, not the frame rate. */
private const val MAX_FRAME_GAP_MS = 500.0

/**
 * Detector cadence: detect on every Nth presented frame, with N the number of frame intervals one detection takes
 * (round trip / frame interval, rounded up, at least 1). Port of `src/detect/cadence.ts`. Pure: all times are
 * wall-clock ms given by the caller; nothing physical uses them.
 */
class Cadence {
    private val frameMs = Ema(0.1)
    private val roundTripMs = Ema(0.1)
    private var lastFrameMs = Double.NaN

    /** Frames presented since the last detection started; infinite before the first. */
    private var framesSince = Double.POSITIVE_INFINITY
    private var requested = false

    /** At least this long between detections, however fast the detector is; 0 for full speed. Android only. */
    var minSpacingMs = 0.0

    /** A frame was presented at wall-clock [nowMs]; true when a detection is due on it. */
    fun onFrame(
        nowMs: Double,
        discontinuity: Boolean,
    ): Boolean {
        val gapMs = nowMs - lastFrameMs
        if (!discontinuity && gapMs > 0 && gapMs < MAX_FRAME_GAP_MS) frameMs.add(gapMs)
        lastFrameMs = nowMs
        framesSince++
        if (discontinuity) requested = true
        return isDue
    }

    val isDue: Boolean get() = requested || framesSince >= everyFrames

    /** The detection for the due frame started. */
    fun started() {
        framesSince = 0.0
        requested = false
    }

    /** The next presented frame is detected whatever the cadence (e.g. a track was lost). */
    fun request() {
        requested = true
    }

    /** A detection finished: wall-clock ms from taking its frame to getting its boxes. */
    fun recordRoundTrip(ms: Double) {
        roundTripMs.add(ms)
    }

    /** Detect every N frames. 1 until both the frame interval and a round trip are known. */
    val everyFrames: Int
        get() {
            val frame = frameMs.value
            val trip = roundTripMs.value
            if (frame.isNaN() || trip.isNaN() || frame <= 0) return 1
            val fullSpeed = min(MAX_EVERY_FRAMES, max(1, ceil(trip / frame).toInt()))
            return max(fullSpeed, (minSpacingMs / frame).roundToInt())
        }

    /** Detections per second at this cadence, NaN until the frame interval is known. */
    val perSecond: Double get() = 1000.0 / (everyFrames * frameMs.value)

    /** Forgets the measurements (a new model or backend), not [minSpacingMs]: detect the next frame. */
    fun reset() {
        frameMs.reset()
        roundTripMs.reset()
        lastFrameMs = Double.NaN
        framesSince = Double.POSITIVE_INFINITY
        requested = false
    }
}
