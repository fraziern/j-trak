package dev.jtrack.core.game

import dev.jtrack.core.detect.jsRound
import dev.jtrack.core.util.jsHypot
import dev.jtrack.core.util.jsToFixed
import dev.jtrack.core.util.median
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt

/*
 * The round score that does not depend on the size of the targets (SPEC N12): how tightly the throws cluster, less
 * up to half for dropping and stopping. Distances are in centimeters, by the gravity the tracker
 * learned: a ball falls at 981 cm/s² however far away the camera is. The app's own, on trial. Pure.
 */

/** Standard gravity. */
const val GRAVITY_CM_PER_S2 = 980.665

/** How fast a throw's points fall with its distance: 61 points at this many cm, 14 at twice as many. */
const val POINTS_SIGMA_CM = 5.0

/** A peak farther than this below the target's center is a low pass, whatever the target's size. */
const val LOW_PASS_CM = 25.0

/** Each stop counts as this much longer than it was, so a quick pickup is not free. */
const val STOP_COST_SEC = 3.0

/** The most that stops can take off the score: tight throws keep at least half of it, with any number of stops. */
const val CONTINUITY_WEIGHT = 0.5

/** The tracker's gravity rests on at least this many flights before it gives a scale; until then it is a guess. */
const val MIN_SCALE_FITS = 8

/** Fewer counted throws than this get no score: a few throws always look consistent. */
const val MIN_SCORE_THROWS = 10

private const val FULL_POINTS = 100

fun pxPerCm(gravityPxPerS2: Double): Double = gravityPxPerS2 / GRAVITY_CM_PER_S2

/** 100 at the center, falling smoothly with the distance and never quite 0. */
fun throwPoints(distCm: Double): Double {
    val sigmas = distCm / POINTS_SIGMA_CM
    return FULL_POINTS * exp(-sigmas * sigmas / 2)
}

/** A peak of the round with the targets it was judged against, a low pass included. */
class JudgedPeak(
    val tSec: Double,
    val xPx: Double,
    val yPx: Double,
    val targets: TargetPair,
)

/** A round's score and its two parts. */
data class RoundScore(
    /** 0 to 100: [consistency], less up to [CONTINUITY_WEIGHT] of it for a low [continuity]. */
    val score: Int,
    /** 0 to 100: the mean points of the throws, by their distance from the middle of their own side's throws. */
    val consistency: Double,
    /** 0 to 1: the time juggled as a share of itself plus the stops, each [STOP_COST_SEC] longer than it was. */
    val continuity: Double,
    /** The typical (RMS) distance of a throw from the middle of its side's throws. */
    val spreadCm: Double,
    val stops: Int,
    /** The longest time juggled without a stop. */
    val nonstopSec: Double,
)

/** Each counted peak's distance in cm from the median place of the peaks on its side. */
private fun ownDistancesCm(
    peaks: List<JudgedPeak>,
    pxPerCm: Double,
): List<Double> =
    peaks
        .filter { it.yPx <= it.targets.right.yPx + LOW_PASS_CM * pxPerCm }
        .groupBy { it.xPx < (it.targets.left.xPx + it.targets.right.xPx) / 2 }
        .values
        .flatMap { side ->
            val x = median(side.map { it.xPx })
            val y = median(side.map { it.yPx })
            side.map { jsHypot(it.xPx - x, it.yPx - y) / pxPerCm }
        }

/**
 * The score of a round's [peaks], low passes included: they do not count as throws, but they are juggling, so they keep
 * a run going. [endSec] is when the round's time ran out, or null for a round the player ended (untimed, or cut short):
 * its time ends with the last counted throw, so walking to the phone is not a stop. The wait before the first peak is
 * not counted. Null with fewer than [MIN_SCORE_THROWS] counted throws.
 */
fun roundScore(
    peaks: List<JudgedPeak>,
    pxPerCm: Double,
    endSec: Double?,
): RoundScore? {
    if (!(pxPerCm > 0) || !pxPerCm.isFinite()) return null
    val distances = ownDistancesCm(peaks, pxPerCm)
    if (distances.size < MIN_SCORE_THROWS) return null
    val consistency = distances.sumOf { throwPoints(it) } / distances.size

    val lastCounted = peaks.filter { it.yPx <= it.targets.right.yPx + LOW_PASS_CM * pxPerCm }.maxOf { it.tSec }
    val times = peaks.map { it.tSec }.sorted().filter { endSec != null || it <= lastCounted }
    val end = max(endSec ?: lastCounted, times.last())
    val stops = dropPeriods(times, end, STOP_SEC)
    val totalSec = end - times.first()
    val stoppedSec = stops.sumOf { it.toSec - it.fromSec }
    // The cost of the stops is added to the time, not taken from the juggling, so many stops cannot use it all up.
    val continuity = if (totalSec > 0) (totalSec - stoppedSec) / (totalSec + STOP_COST_SEC * stops.size) else 0.0

    // The runs lie between the stops.
    val starts = listOf(times.first()) + stops.map { it.toSec }
    val ends = stops.map { it.fromSec } + end
    return RoundScore(
        score = jsRound(consistency * (1 - CONTINUITY_WEIGHT * (1 - continuity))),
        consistency = consistency,
        continuity = continuity,
        spreadCm = sqrt(distances.sumOf { it * it } / distances.size),
        stops = stops.size,
        nonstopSec = starts.zip(ends).maxOf { (from, to) -> to - from },
    )
}

/** "consistency 71 · continuity 88%". */
fun scorePartsText(s: RoundScore): String =
    "consistency ${jsToFixed(s.consistency, 0)} \u00b7 continuity ${jsToFixed(FULL_POINTS * s.continuity, 0)}%"
