package dev.jtrack.core.game

import dev.jtrack.core.track.GravityEstimatorOptions
import dev.jtrack.core.util.jsHypot
import dev.jtrack.core.util.median
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sqrt

/*
 * Points that do not depend on the size of the targets (SPEC N12): each throw's by its distance from the target's
 * center in centimeters, times a multiplier for juggling without a stop. The centimeters come from the gravity the
 * tracker learned: a ball falls at 981 cm/s² however far away the camera is. The app's own, on trial. Pure.
 */

/** Standard gravity. */
const val GRAVITY_CM_PER_S2 = 980.665

/** How fast a throw's points fall with its distance: 61 points at this many cm, 14 at twice as many. */
const val POINTS_SIGMA_CM = 8.0

/** A peak farther than this below the target's center is a low pass, whatever the target's size. */
const val LOW_PASS_CM = 25.0

/**
 * A round's scale counts as measured after this many gravity fits in the round: the tracker's estimate then rests on
 * them alone (its window), so a phone moved since the last round does not leave the old scale in this one.
 */
val ROUND_SCALE_FITS = GravityEstimatorOptions().window

/** Fewer counted throws than this get no spread: a few throws always look consistent. */
const val MIN_SPREAD_THROWS = 10

private const val FULL_POINTS = 100
private const val TENTHS = 10
private const val TENTHS_PER_MINUTE = 600

fun pxPerCm(gravityPxPerS2: Double): Double = gravityPxPerS2 / GRAVITY_CM_PER_S2

/** 100 at the center, falling smoothly with the distance and never quite 0. */
fun throwPoints(distCm: Double): Double {
    val sigmas = distCm / POINTS_SIGMA_CM
    return FULL_POINTS * exp(-sigmas * sigmas / 2)
}

/** Juggling this long without a stop takes the multiplier one step up. */
const val MULTIPLIER_STEP_SEC = 10.0

/** The multiplier's steps; it stays at the last. */
val MULTIPLIERS = listOf(1, 2, 4)

/**
 * What a throw's points are multiplied by: one step up for every [MULTIPLIER_STEP_SEC] of juggling, and one step down
 * for a stop ([STOP_SEC] without a peak), however long, after which the time to the next step starts over. A peak found
 * after a newer one does not undo a stop between them: throws come far closer together, so that is very rare.
 */
class NonstopMultiplier {
    private var step = 0

    /** When the time toward the next step began, and the newest peak; null before the first peak. */
    private var fromSec = 0.0
    private var lastSec: Double? = null

    fun reset() {
        step = 0
        lastSec = null
    }

    /** The multiplier for a peak at round time [tSec]. Low passes are juggling too, so they are to be told as well. */
    fun onPeak(tSec: Double): Int {
        val last = lastSec
        if (last == null) {
            fromSec = tSec
        } else if (tSec - last >= STOP_SEC) {
            step = max(0, step - 1)
            fromSec = tSec
        }
        lastSec = max(tSec, last ?: tSec)
        while (step < MULTIPLIERS.lastIndex && tSec - fromSec >= MULTIPLIER_STEP_SEC) {
            step++
            fromSec += MULTIPLIER_STEP_SEC
        }
        return MULTIPLIERS[step]
    }

    /** The multiplier to show at round time [nowSec]: a stop shows once no peak can still turn up that prevents it. */
    fun at(nowSec: Double): Int {
        val stopped = lastSec?.let { nowSec - it >= STOP_SEC + PEAK_LAG_SEC } ?: false
        return MULTIPLIERS[if (stopped) max(0, step - 1) else step]
    }
}

/** What else is kept of a round with these points. A record that has it was scored this way. */
data class RoundSteadiness(
    /**
     * The typical (RMS) distance of a throw from the middle of its side's throws, wherever the targets are. Null with
     * fewer than [MIN_SPREAD_THROWS] throws, or when the scale was never learned.
     */
    val spreadCm: Double?,
    val stops: Int,
    /** The longest time juggled without a stop. */
    val nonstopSec: Double,
    /** The highest multiplier in that time. */
    val nonstopMultiplier: Int = 1,
)

/** The multiplier that [sec] of juggling reaches from 1x. */
fun multiplierAfter(sec: Double): Int {
    val steps = (sec / MULTIPLIER_STEP_SEC).toInt()
    return MULTIPLIERS[steps.coerceIn(0, MULTIPLIERS.lastIndex)]
}

/** The longest nonstop time as `m:ss.t`, cut and not rounded, so 0:10.0 is never short of the 2x it reached. */
fun nonstopClock(s: RoundSteadiness): String {
    val tenths = floor(max(0.0, s.nonstopSec) * TENTHS + 1e-6).toLong()
    val (minutes, rest) = Pair(tenths / TENTHS_PER_MINUTE, tenths % TENTHS_PER_MINUTE)
    return "$minutes:${(rest / TENTHS).toString().padStart(2, '0')}.${rest % TENTHS}"
}

/** What the summary says after the clock: "Streak (4x)", without the multiplier at 1x. */
fun streakLabel(s: RoundSteadiness): String {
    val reached = s.nonstopMultiplier
    return if (reached > 1) "Streak (${reached}x)" else "Streak"
}

private fun spreadCm(
    counted: List<HitResult>,
    pxPerCm: Double?,
): Double? {
    if (pxPerCm == null || counted.size < MIN_SPREAD_THROWS) return null
    val distances =
        counted.groupBy { it.side }.values.flatMap { side ->
            val x = median(side.map { it.peak.xPx })
            val y = median(side.map { it.peak.yPx })
            side.map { jsHypot(it.peak.xPx - x, it.peak.yPx - y) / pxPerCm }
        }
    return sqrt(distances.sumOf { it * it } / distances.size)
}

/**
 * How steady a round with these [peaks] was. [endSec] is when the round's time ran out, or null for a round the player
 * ended (untimed, or cut short): its time ends with the last counted throw, so walking to the phone is not a stop. The
 * wait before the first peak is not one either. Null without a counted throw.
 */
fun roundSteadiness(
    peaks: List<RunPeak>,
    pxPerCm: Double?,
    endSec: Double?,
): RoundSteadiness? {
    val lastCounted = peaks.filter { it.result != null }.maxOfOrNull { it.tSec } ?: return null
    val times = peaks.map { it.tSec }.sorted().filter { endSec != null || it <= lastCounted }
    val end = max(endSec ?: lastCounted, times.last())
    val stops = dropPeriods(times, end, STOP_SEC)
    // The runs lie between the stops.
    val starts = listOf(times.first()) + stops.map { it.toSec }
    val ends = stops.map { it.fromSec } + end
    val (from, to) = starts.zip(ends).maxBy { (from, to) -> to - from }
    return RoundSteadiness(
        spreadCm = spreadCm(peaks.mapNotNull { it.result }, pxPerCm),
        stops = stops.size,
        nonstopSec = to - from,
        nonstopMultiplier = peaks.filter { it.tSec in from..to }.maxOfOrNull { it.multiplier } ?: 1,
    )
}
