package dev.jtrack.core.game

import dev.jtrack.core.util.jsHypot
import dev.jtrack.core.util.median
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

// The round dashboard's numbers (SPEC 5.8). Port of `src/game/roundMetrics.ts`. Pure: no clock. Totals, accuracy and
// streaks come from Stats; here are the spread, the change over the round and against earlier rounds, and the tempo.

internal fun meanOrNull(xs: List<Double>) = if (xs.isEmpty()) null else xs.fold(0.0) { a, b -> a + b } / xs.size

/** Sample standard deviation; null under 2 values. */
fun sampleSd(values: List<Double>): Double? {
    val m = meanOrNull(values)
    if (m == null || values.size < 2) return null
    return sqrt(values.fold(0.0) { a, v -> a + (v - m) * (v - m) } / (values.size - 1))
}

data class Spread(
    /** SD of the height offset, in target radii. */
    val upRadii: Double?,
    /** SD of the sideways offset, in target radii. */
    val outRadii: Double?,
)

fun sideSpread(
    throws: List<RoundThrow>,
    side: Side,
): Spread {
    val own = throws.filter { it.side == side }
    return Spread(sampleSd(own.map { it.upRadii }), sampleSd(own.map { it.outRadii }))
}

data class Portion(
    val throws: Int,
    val accuracy: Double?,
    val meanScore: Double?,
    /**
     * How tightly the peaks cluster, in target radii: the root of the summed height and sideways variances, each side
     * about its own mean (so the two sides' different biases do not count). Null without a side that has 2 throws.
     */
    val spreadRadii: Double?,
)

data class SpreadParts(
    val upRadii: Double,
    val outRadii: Double,
)

/**
 * The height and sideways spread (SD, target radii) of the throws, each side about its own mean and the two pooled;
 * null without a side that has 2 throws.
 */
fun pooledSpreadParts(throws: List<RoundThrow>): SpreadParts? {
    var upSq = 0.0
    var outSq = 0.0
    var freedom = 0
    for (side in listOf(Side.LEFT, Side.RIGHT)) {
        val own = throws.filter { it.side == side }
        if (own.size < 2) continue
        val spread = sideSpread(own, side)
        val up = spread.upRadii ?: 0.0
        val out = spread.outRadii ?: 0.0
        upSq += up * up * (own.size - 1)
        outSq += out * out * (own.size - 1)
        freedom += own.size - 1
    }
    return if (freedom > 0) SpreadParts(sqrt(upSq / freedom), sqrt(outSq / freedom)) else null
}

fun pooledSpread(throws: List<RoundThrow>) = pooledSpreadParts(throws)?.let { jsHypot(it.upRadii, it.outRadii) }

private fun portion(throws: List<RoundThrow>) =
    Portion(
        throws = throws.size,
        accuracy = meanOrNull(throws.map { if (it.hit) 1.0 else 0.0 }),
        meanScore = meanOrNull(throws.map { it.score.toDouble() }),
        spreadRadii = pooledSpread(throws),
    )

class Thirds(
    val first: Portion,
    val last: Portion,
)

/** The throws in the first and the last third of the round's time. */
fun firstAndLastThird(
    throws: List<RoundThrow>,
    endSec: Double,
) = Thirds(
    first = portion(throws.filter { it.tSec < endSec / 3 }),
    last = portion(throws.filter { it.tSec >= (2 * endSec) / 3 }),
)

/** A gap longer than this many median gaps is a pause or a missed peak: not a beat. Nor is a drop. */
const val PAUSE_GAP_FACTOR = 1.75

data class TempoPoint(
    val tSec: Double,
    val bpm: Double,
    /** Points in different runs have a left-out gap between them. */
    val run: Int,
)

class Tempo(
    /** Beats (peaks) per minute over every counted gap; null without one. */
    val averageBpm: Double?,
    val minBpm: Double?,
    val maxBpm: Double?,
    /** The rolling tempo; empty when no run has [TEMPO_WINDOW] gaps. */
    val series: List<TempoPoint>,
    /** Every counted gap between beats, in seconds (drops, pauses and seeks left out). */
    val gapsSec: List<Double>,
)

private class Gap(
    val fromSec: Double,
    val toSec: Double,
)

private fun beatsOf(throws: List<RoundThrow>): List<RoundThrow> {
    val beats = ArrayList<RoundThrow>()
    for (t in throws.sortedBy { it.tSec }) {
        val last = beats.lastOrNull()
        if (last == null || last.segment != t.segment || t.tSec - last.tSec >= SAME_BEAT_SEC) beats.add(t)
    }
    return beats
}

/** The gaps between beats: null across a segment change. */
private fun gapsOf(beats: List<RoundThrow>): List<Gap?> =
    (1 until beats.size).map { i ->
        val a = beats[i - 1]
        val b = beats[i]
        if (a.segment == b.segment) Gap(a.tSec, b.tSec) else null
    }

fun tempoOf(throws: List<RoundThrow>): Tempo {
    val gaps = gapsOf(beatsOf(throws))
    val lengths = gaps.filterNotNull().map { it.toSec - it.fromSec }.filter { it < DROP_SEC }
    val medianSec = median(lengths)

    val runs = arrayListOf(ArrayList<Gap>())
    for (g in gaps) {
        val sec = if (g == null) 0.0 else g.toSec - g.fromSec
        // No tempo is counted across a drop, however slow the juggling.
        if (g != null && sec < DROP_SEC && sec <= PAUSE_GAP_FACTOR * medianSec) {
            runs.last().add(g)
        } else {
            runs.add(ArrayList())
        }
    }
    var count = 0
    var totalSec = 0.0
    val series = ArrayList<TempoPoint>()
    val gapsSec = ArrayList<Double>()
    runs.forEachIndexed { runIndex, run ->
        for (g in run) {
            count++
            totalSec += g.toSec - g.fromSec
            gapsSec.add(g.toSec - g.fromSec)
        }
        for (i in 0..(run.size - TEMPO_WINDOW)) {
            val fromSec = run[i].fromSec
            val toSec = run[i + TEMPO_WINDOW - 1].toSec
            if (!(toSec > fromSec)) continue
            series.add(TempoPoint((fromSec + toSec) / 2, (60 * TEMPO_WINDOW) / (toSec - fromSec), runIndex))
        }
    }
    val bpms = series.map { it.bpm }
    return Tempo(
        averageBpm = if (totalSec > 0) (60 * count) / totalSec else null,
        minBpm = bpms.reduceOrNull { a, b -> min(a, b) },
        maxBpm = bpms.reduceOrNull { a, b -> max(a, b) },
        series = series,
        gapsSec = gapsSec,
    )
}

/** How many earlier rounds of the same kind a round is compared with. */
const val COMPARED_ROUNDS = 5

data class PreviousRounds(
    val rounds: Int,
    /** Null for untimed runs and rounds cut short: their lengths differ, so their totals say nothing. */
    val points: Double?,
    val accuracy: Double?,
    val meanScore: Double?,
    val bestStreak: Double,
)

/** A timed round that ran at least this share of its length counts as a full one. */
private const val FULL_ROUND_FRAC = 0.95

fun ranInFull(
    durationSec: Double,
    plannedSec: Double,
) = durationSec >= FULL_ROUND_FRAC * plannedSec

/**
 * The mean of the newest earlier rounds (oldest first) of the same length; null for none. Rounds ended early are left
 * out, and [durationSec] is how long this one ran: cut short, its points are not compared.
 */
fun previousRounds(
    history: List<RoundRecord>,
    plannedSec: Double,
    durationSec: Double,
    /** Whether this round's points are by the distance in cm: rounds with the other points are left out. */
    inCm: Boolean = false,
): PreviousRounds? {
    val like =
        history
            .filter { it.plannedSec == plannedSec && it.throws > 0 && (it.steadiness != null) == inCm }
            .filter { ranInFull(it.durationSec, plannedSec) }
            .takeLast(COMPARED_ROUNDS)
    if (like.isEmpty()) return null
    return PreviousRounds(
        rounds = like.size,
        points =
            if (plannedSec == 0.0 || !ranInFull(durationSec, plannedSec)) {
                null
            } else {
                meanOrNull(like.map { it.points.toDouble() })
            },
        accuracy = meanOrNull(like.map { it.hits.toDouble() / it.throws }),
        meanScore = meanOrNull(like.map { it.points.toDouble() / it.throws }),
        bestStreak = meanOrNull(like.map { it.bestStreak.toDouble() }) ?: 0.0,
    )
}
