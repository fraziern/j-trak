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

/** A place where a ball is seen less often than this is one that juggled balls fly through. */
private const val MIN_SEEN_SHARE = 0.2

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
 * Android only: it places the targets while they are edited (SPEC N13). Pure; times are frame times in seconds.
 */
class HoldWatch {
    /** A place where a ball is, within its own width of where it was first seen. */
    private class Spot(
        val firstXPx: Double,
        val firstYPx: Double,
        val sizePx: Double,
        val sinceSec: Double,
    ) {
        var seenSec = sinceSec
            private set
        var reported = false
        private var meanXPx = firstXPx
        private var meanYPx = firstYPx
        private var seen = 1
        private var rounds = 1

        fun see(ball: Spot) {
            seen++
            val weight = max(MIN_MEAN_WEIGHT, 1.0 / seen)
            meanXPx += weight * (ball.firstXPx - meanXPx)
            meanYPx += weight * (ball.firstYPx - meanYPx)
            seenSec = ball.sinceSec
        }

        /** Another round of the detector, whether it saw this ball or not. */
        fun countRound() {
            rounds++
        }

        fun distancePx(other: Spot): Double = hypot(firstXPx - other.firstXPx, firstYPx - other.firstYPx)

        fun missing(tSec: Double): Boolean = tSec - seenSec > MISSED_SEC + SLACK_SEC

        fun held(tSec: Double): Boolean {
            val longEnough = tSec - sinceSec >= HOLD_SEC - SLACK_SEC
            return longEnough && seen >= MIN_SEEN_SHARE * rounds
        }

        fun mean() = HeldBall(meanXPx, meanYPx)
    }

    private val spots = mutableListOf<Spot>()
    private var lastSec = Double.NEGATIVE_INFINITY
    private var reported = false

    /** A ball of the reported hold has left its place. */
    private var oneLeft = false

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
        if (spots.size < 2) {
            reported = false
            return null
        }
        // A ball that came up just now may still be moving, or be one more to wait for.
        if (inOneHand() || !isNews() || !spots.all { it.held(tSec) }) return null
        reported = true
        oneLeft = false
        spots.forEach { it.reported = true }
        return spots.map { it.mean() }.sortedBy { it.xPx }
    }

    /** Gives each ball [up] to the place it is in, or a new one, and forgets the places without a ball. */
    private fun match(
        tSec: Double,
        up: List<Spot>,
    ) {
        if (spots.any { it.reported && it.missing(tSec) }) oneLeft = true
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

    /** Not the hold that was reported, nor that one with a ball more or less. */
    private fun isNews(): Boolean = !reported || (oneLeft && spots.any { !it.reported })

    private fun inOneHand(): Boolean =
        spots.size == 2 && spots[0].distancePx(spots[1]) < MIN_APART_SIZES * max(spots[0].sizePx, spots[1].sizePx)

    fun reset() {
        spots.clear()
        lastSec = Double.NEGATIVE_INFINITY
        reported = false
        oneLeft = false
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
