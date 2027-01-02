package dev.jtrack.core.detect

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow

/** How long the balls are held still before the hold counts. */
const val HOLD_SEC = 1.0

/** A ball the detector misses for no longer than this is still held. */
private const val MISSED_SEC = 0.3

/** Slack for frame times that fall just short of a whole interval. */
private const val SLACK_SEC = 0.01

/** Two balls closer together than this many ball widths are in one hand, and mark no places. */
private const val MIN_APART_SIZES = 2.5

/** A box seen in a smaller share of the detector's rounds than this is not a ball held there. */
private const val MIN_SEEN_SHARE = 0.2

/** Two of the balls are seen at least this often; juggled balls only pass through a place. */
private const val STEADY_SEEN_SHARE = 0.4

/** A held ball strays less than this from its mean place (deviation, in ball widths); a flying one sweeps on. */
private const val MAX_STRAY_SIZES = 0.35

/** The least weight of a new sighting in a ball's mean place: about the last second counts. */
private const val MIN_MEAN_WEIGHT = 0.05

/** A ball held still: its mean center over about the last second, in unmirrored video pixels. */
data class HeldBall(
    val xPx: Double,
    val yPx: Double,
)

/**
 * Notices two or more balls held up still, from the detector's boxes alone. Up is the upper half of the picture; balls
 * lower down do not matter. Each ball has its own time, so a false box does not start the others again. Each hold is
 * reported once; the next one needs a ball held in a new place after one left its own, or fewer than two balls up.
 * Juggled balls can be seen again and again in one place, but they do not stay still there. Android only: it places the
 * targets while they are edited (SPEC N13). Pure; times are frame times in seconds.
 */
class HoldWatch {
    /** A place where a ball is, within its own width of where it was first seen. */
    private class Spot(
        val firstXPx: Double,
        val firstYPx: Double,
        val sizePx: Double,
        val sinceSec: Double,
    ) {
        private var seenSec = sinceSec
        private var meanXPx = firstXPx
        private var meanYPx = firstYPx
        private var varPx2 = 0.0
        private var seen = 1
        private var rounds = 1

        private val still: Boolean get() = varPx2 <= (MAX_STRAY_SIZES * sizePx).pow(2)

        fun see(ball: Spot) {
            seen++
            val weight = max(MIN_MEAN_WEIGHT, 1.0 / seen)
            val dxPx = ball.firstXPx - meanXPx
            val dyPx = ball.firstYPx - meanYPx
            meanXPx += weight * dxPx
            meanYPx += weight * dyPx
            varPx2 = (1 - weight) * (varPx2 + weight * (dxPx * dxPx + dyPx * dyPx))
            seenSec = ball.sinceSec
        }

        /** Another round of the detector, whether it saw this ball or not. */
        fun countRound() {
            rounds++
        }

        fun distancePx(other: Spot): Double = hypot(firstXPx - other.firstXPx, firstYPx - other.firstYPx)

        fun seenShare(): Double = seen.toDouble() / rounds

        fun missing(tSec: Double): Boolean = tSec - seenSec > MISSED_SEC + SLACK_SEC

        fun heldStill(tSec: Double): Boolean = still && tSec - sinceSec >= HOLD_SEC - SLACK_SEC

        fun mean() = HeldBall(meanXPx, meanYPx)
    }

    private val spots = mutableListOf<Spot>()
    private var lastSec = Double.NEGATIVE_INFINITY

    /** Where the balls of the reported hold are, and any that joined them since; empty without one. */
    private val reported = mutableListOf<Spot>()

    /**
     * The detector's balls in the frame at [tSec]. Returns the held balls, from left to right, once all that are up
     * have been still for [HOLD_SEC].
     */
    fun onDetections(
        tSec: Double,
        detections: List<Detection>,
        frameHeightPx: Double,
    ): List<HeldBall>? {
        if (tSec < lastSec) reset()
        lastSec = tSec
        match(tSec, detections.map { spotOf(tSec, it) }.filter { it.firstYPx < frameHeightPx / 2 })
        if (spots.size < 2) reported.clear()
        // A box that is hardly ever there is not a ball.
        val balls = spots.filterNot { it.heldStill(tSec) && it.seenShare() < MIN_SEEN_SHARE }
        if (!isNews(tSec, balls) || !isHold(tSec, balls)) return null
        reported.clear()
        reported.addAll(balls)
        return balls.map { it.mean() }.sortedBy { it.xPx }
    }

    /** Gives each ball [up] to the place it is in, or a new one, and forgets the places without a ball. */
    private fun match(
        tSec: Double,
        up: List<Spot>,
    ) {
        spots.removeAll { it.missing(tSec) }
        spots.forEach { it.countRound() }
        val free = spots.toMutableList()
        for (ball in up) {
            val spot = free.minByOrNull { it.distancePx(ball) }?.takeIf { it.distancePx(ball) <= it.sizePx }
            if (spot == null) {
                spots.add(ball)
            } else {
                free.remove(spot)
                spot.see(ball)
            }
        }
    }

    /**
     * Whether [balls] can be another hold than the reported one: one of its balls has left, and another is in a new
     * place. A ball that joins while all the others stay becomes part of the reported hold.
     */
    private fun isNews(
        tSec: Double,
        balls: List<Spot>,
    ): Boolean {
        if (reported.isEmpty()) return true
        val added = balls.filter { ball -> reported.none { it.distancePx(ball) <= it.sizePx } }
        val oneLeft = reported.any { place -> spots.none { place.distancePx(it) <= place.sizePx } }
        if (!oneLeft) reported.addAll(added.filter { it.heldStill(tSec) })
        return oneLeft && added.isNotEmpty()
    }

    /** All [balls] are still (one that came up just now may be moving, or be one more to wait for), in two hands. */
    private fun isHold(
        tSec: Double,
        balls: List<Spot>,
    ): Boolean {
        val steady = balls.count { it.seenShare() >= STEADY_SEEN_SHARE }
        return steady >= 2 && balls.all { it.heldStill(tSec) } && !inOneHand(balls)
    }

    private fun inOneHand(balls: List<Spot>): Boolean =
        balls.size == 2 && balls[0].distancePx(balls[1]) < MIN_APART_SIZES * max(balls[0].sizePx, balls[1].sizePx)

    fun reset() {
        spots.clear()
        reported.clear()
        lastSec = Double.NEGATIVE_INFINITY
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
