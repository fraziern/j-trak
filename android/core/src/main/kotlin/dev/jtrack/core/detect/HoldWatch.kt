package dev.jtrack.core.detect

import kotlin.math.hypot
import kotlin.math.max

/** How long the balls are held still before the hold counts. */
const val HOLD_SEC = 1.0

/** A ball the detector misses for no longer than this is still held. */
private const val MISSED_SEC = 0.3

/** Slack for frame times that fall just short of a whole interval. */
private const val SLACK_SEC = 0.01

/** Two balls closer together than this many ball widths are in one hand, and mark no places. */
private const val MIN_APART_SIZES = 2.5

/** A ball held still: its mean center over the hold, in unmirrored video pixels. */
data class HeldBall(
    val xPx: Double,
    val yPx: Double,
)

/**
 * Notices two or more balls held up still, from the detector's boxes alone. Up is the upper half of the picture; balls
 * lower down do not matter. Each hold is reported once; the next one needs a ball to move by more than its own width,
 * or fewer than two balls up. Android only: it places the targets while they are edited (SPEC N13). Pure; times are
 * frame times in seconds.
 */
class HoldWatch {
    /** One ball of the hold: where it was first seen, and the sum of where it was seen since. */
    private class Spot(
        val firstXPx: Double,
        val firstYPx: Double,
        val sizePx: Double,
        var seenSec: Double,
    ) {
        private var sumXPx = firstXPx
        private var sumYPx = firstYPx
        private var count = 1

        fun add(
            tSec: Double,
            ball: Spot,
        ) {
            sumXPx += ball.firstXPx
            sumYPx += ball.firstYPx
            count++
            seenSec = tSec
        }

        fun distancePx(other: Spot): Double = hypot(firstXPx - other.firstXPx, firstYPx - other.firstYPx)

        fun mean() = HeldBall(sumXPx / count, sumYPx / count)
    }

    private val spots = mutableListOf<Spot>()
    private var sinceSec = Double.NaN
    private var lastSec = Double.NEGATIVE_INFINITY
    private var reported = false

    /** The detector's balls in the frame at [tSec]. Returns the held balls when they have been still for [HOLD_SEC]. */
    fun onDetections(
        tSec: Double,
        detections: List<Detection>,
        frameHeightPx: Double,
    ): List<HeldBall>? {
        if (tSec < lastSec) reset()
        lastSec = tSec
        val up = detections.map { spotOf(tSec, it) }.filter { it.firstYPx < frameHeightPx / 2 }
        match(tSec, up)
        val still = tSec - sinceSec >= HOLD_SEC - SLACK_SEC
        if (reported || !still) return null
        if (spots.size < 2 || inOneHand()) return null
        reported = true
        return spots.map { it.mean() }
    }

    /** Adds the balls [up] to the hold, or starts it again when one moved, came or went. */
    private fun match(
        tSec: Double,
        up: List<Spot>,
    ) {
        val lost = spots.removeAll { tSec - it.seenSec > MISSED_SEC + SLACK_SEC }
        val unseen = spots.toMutableList()
        val new = mutableListOf<Spot>()
        for (ball in up) {
            val spot = unseen.minByOrNull { it.distancePx(ball) }?.takeIf { it.distancePx(ball) <= it.sizePx }
            if (spot == null) {
                new.add(ball)
            } else {
                unseen.remove(spot)
                spot.add(tSec, ball)
            }
        }
        // A new ball while another is missing is that ball, somewhere else.
        if (spots.size < 2 || (new.isNotEmpty() && unseen.isNotEmpty())) {
            restart(tSec, up)
        } else if (new.isNotEmpty() || lost) {
            // A ball the detector finds or loses late does not make a new hold of one that was reported.
            spots.addAll(new)
            if (!reported) restart(tSec, spots.toList())
        }
    }

    private fun restart(
        tSec: Double,
        balls: List<Spot>,
    ) {
        val fresh = balls.map { Spot(it.mean().xPx, it.mean().yPx, it.sizePx, it.seenSec) }
        spots.clear()
        spots.addAll(fresh)
        sinceSec = tSec
        reported = false
    }

    private fun inOneHand(): Boolean =
        spots.size == 2 && spots[0].distancePx(spots[1]) < MIN_APART_SIZES * max(spots[0].sizePx, spots[1].sizePx)

    fun reset() {
        spots.clear()
        sinceSec = Double.NaN
        lastSec = Double.NEGATIVE_INFINITY
        reported = false
    }

    private fun spotOf(
        tSec: Double,
        d: Detection,
    ) = Spot(
        (d.box.x1 + d.box.x2) / 2,
        (d.box.y1 + d.box.y2) / 2,
        max(d.box.x2 - d.box.x1, d.box.y2 - d.box.y1),
        tSec,
    )
}
