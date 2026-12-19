package dev.jtrack.core.track

import dev.jtrack.core.util.jsHypot
import kotlin.math.abs
import kotlin.math.min

/** A ring's position, in unmirrored video pixels. */
data class RingPosition(
    val xPx: Double,
    val yPx: Double,
)

/** Options of [LiveErrorMeter]; the same defaults as the web app's `LiveErrorOptions`. */
data class LiveErrorOptions(
    /** How long a frame's rings are kept, in seconds. */
    val keepSec: Double = 1.0,
    /** A detection farther than this from every ring is not counted (no track for it). */
    val maxPairPx: Double = 150.0,
    /** Weight of a new error in the running averages. */
    val rate: Double = 0.05,
)

/**
 * How far the rings you see are from the balls: the ring of a track is drawn where the filter had it at that frame,
 * and a few frames later the detector reports where the balls were. Port of `LiveErrorMeter` in `liveError.ts`.
 */
class LiveErrorMeter(
    private val farPx: Double,
    opts: LiveErrorOptions = LiveErrorOptions(),
) {
    private class Frame(
        val tSec: Double,
        val rings: List<RingPosition>,
    )

    private val keepSec = opts.keepSec
    private val maxPairPx = opts.maxPairPx
    private val rate = opts.rate
    private val frames = ArrayDeque<Frame>()

    /** Running mean of the ring error in px, or NaN before any comparison. */
    var meanPx = Double.NaN
        private set

    /** Running share of comparisons farther than `farPx`, or NaN. */
    var farFraction = Double.NaN
        private set

    /** The rings drawn for the frame at [tSec]. */
    fun record(
        tSec: Double,
        rings: List<RingPosition>,
    ) {
        frames.addLast(Frame(tSec, rings.toList()))
        while (frames.size > 1 && tSec - frames.first().tSec > keepSec) frames.removeFirst()
    }

    /** The detector's ball centers in the frame at [tSec]: compare each with its nearest ring. */
    fun compare(
        tSec: Double,
        centers: List<RingPosition>,
    ) {
        val frame = frames.firstOrNull { abs(it.tSec - tSec) < FRAME_MATCH_SEC }
        if (frame == null || frame.rings.isEmpty()) return
        for (c in centers) {
            var nearest = Double.POSITIVE_INFINITY
            for (r in frame.rings) nearest = min(nearest, jsHypot(c.xPx - r.xPx, c.yPx - r.yPx))
            if (nearest > maxPairPx) continue
            val far = if (nearest > farPx) 1.0 else 0.0
            meanPx = if (meanPx.isNaN()) nearest else meanPx + rate * (nearest - meanPx)
            farFraction = if (farFraction.isNaN()) far else farFraction + rate * (far - farFraction)
        }
    }

    fun reset() {
        frames.clear()
        meanPx = Double.NaN
        farFraction = Double.NaN
    }

    private companion object {
        const val FRAME_MATCH_SEC = 1e-6
    }
}
