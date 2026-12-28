package dev.jtrack.core.game

import kotlin.math.max
import kotlin.math.sqrt

/**
 * Session statistics for scored peaks. Port of `src/game/stats.ts`. Pure. [addResult] is a reducer over [HitResult]s;
 * [summarize] turns the running totals into the numbers the panel shows.
 *
 * - Hits are counted by `result.hit`, not by `score > 0` (a hit on the very edge scores 0).
 * - Low passes (`evaluatePeak` returned null) never reach here: they are neither hits nor misses.
 * - The mean score counts a miss as 0, so it falls as accuracy falls.
 * - A streak is consecutive hits; any miss ends it.
 * - Sides are video-space ([Side]); mapping them to what the player sees is a display matter.
 * - Peak-height consistency is the sample standard deviation of the peak's vertical offset from the target center
 *   (`dyPx`), by Welford's running algorithm so a long session stays accurate.
 */
data class SideCounts(
    val scored: Int = 0,
    val hits: Int = 0,
    /** Points from this side's throws (a miss adds 0). */
    val score: Int = 0,
)

/** What the big score counts: the points, or 1 per hit. */
enum class ScoreMode(
    val code: String,
) {
    POINTS("points"),
    HITS("hits"),
    ;

    companion object {
        /** The mode saved under [code], or null for anything else. */
        fun fromCode(code: String?): ScoreMode? = entries.firstOrNull { it.code == code }
    }
}

/** Welford's running mean and sum of squared deviations. */
data class Running(
    val n: Int = 0,
    val mean: Double = 0.0,
    val m2: Double = 0.0,
)

data class SessionStats(
    val scored: Int = 0,
    val hits: Int = 0,
    val scoreSum: Int = 0,
    /** What the multiplier added (SPEC N12), on top of the throws' own scores. */
    val bonusPoints: Int = 0,
    /** Consecutive hits now. */
    val streak: Int = 0,
    val bestStreak: Int = 0,
    val left: SideCounts = SideCounts(),
    val right: SideCounts = SideCounts(),
    /** Vertical offset of each peak from its target's center, px (negative is above it). */
    val dyPx: Running = Running(),
    /** Throws scored while the throw rate was on tempo, fast or slow against the metronome. */
    val onTempo: Int = 0,
    val fast: Int = 0,
    val slow: Int = 0,
)

fun emptyStats(): SessionStats = SessionStats()

private fun SideCounts.plus(
    hit: Boolean,
    score: Int,
) = SideCounts(scored + 1, hits + (if (hit) 1 else 0), this.score + score)

private fun Running.plus(x: Double): Running {
    val next = n + 1
    val delta = x - mean
    val nextMean = mean + delta / next
    return Running(next, nextMean, m2 + delta * (x - nextMean))
}

/**
 * The stats after one more scored peak. Returns new totals; the argument is not changed. [tempo] is how the throw rate
 * stood against the metronome, null when it is off or far off: it is only counted (the points are not changed).
 */
fun addResult(
    stats: SessionStats,
    result: HitResult,
    tempo: TempoClass? = null,
): SessionStats {
    val streak = if (result.hit) stats.streak + 1 else 0
    val score = result.score
    return SessionStats(
        scored = stats.scored + 1,
        hits = stats.hits + (if (result.hit) 1 else 0),
        scoreSum = stats.scoreSum + score,
        bonusPoints = stats.bonusPoints,
        streak = streak,
        bestStreak = max(stats.bestStreak, streak),
        left = if (result.side == Side.LEFT) stats.left.plus(result.hit, score) else stats.left,
        right = if (result.side == Side.RIGHT) stats.right.plus(result.hit, score) else stats.right,
        dyPx = if (result.dyPx.isFinite()) stats.dyPx.plus(result.dyPx) else stats.dyPx,
        onTempo = stats.onTempo + (if (tempo == TempoClass.ON_TEMPO) 1 else 0),
        fast = stats.fast + (if (tempo == TempoClass.FAST) 1 else 0),
        slow = stats.slow + (if (tempo == TempoClass.SLOW) 1 else 0),
    )
}

/** The stats with bonus points added (the multiplier's). */
fun addBonus(
    stats: SessionStats,
    points: Int,
): SessionStats = stats.copy(bonusPoints = stats.bonusPoints + points)

data class SideSummary(
    val scored: Int,
    val hits: Int,
    val score: Int,
    /** hits / scored, or null before the first throw on this side. */
    val accuracy: Double?,
)

data class StatsSummary(
    val scored: Int,
    val hits: Int,
    val misses: Int,
    /** hits / scored in 0-1, or null before the first throw. */
    val accuracy: Double?,
    /** Mean score with a miss as 0, or null before the first throw. */
    val meanScore: Double?,
    /** The points so far: the sum of every throw's score (a miss adds 0) plus bonus points. */
    val totalScore: Int,
    val streak: Int,
    val bestStreak: Int,
    val left: SideSummary,
    val right: SideSummary,
    /** Sample standard deviation of the peak height offset, px; null under 2 throws. */
    val heightStdPx: Double?,
    /** Mean peak height offset from the target center, px (negative is above it); null before the first throw. */
    val heightBiasPx: Double?,
    /** Throws scored on tempo, fast and slow against the metronome (all 0 with it off). */
    val onTempo: Int,
    val fast: Int,
    val slow: Int,
)

private fun summarizeSide(c: SideCounts): SideSummary {
    val accuracy = if (c.scored > 0) c.hits.toDouble() / c.scored else null
    return SideSummary(c.scored, c.hits, c.score, accuracy)
}

fun summarize(stats: SessionStats): StatsSummary =
    StatsSummary(
        scored = stats.scored,
        hits = stats.hits,
        misses = stats.scored - stats.hits,
        accuracy = if (stats.scored > 0) stats.hits.toDouble() / stats.scored else null,
        meanScore = if (stats.scored > 0) stats.scoreSum.toDouble() / stats.scored else null,
        totalScore = stats.scoreSum + stats.bonusPoints,
        streak = stats.streak,
        bestStreak = stats.bestStreak,
        left = summarizeSide(stats.left),
        right = summarizeSide(stats.right),
        heightStdPx = if (stats.dyPx.n >= 2) sqrt(stats.dyPx.m2 / (stats.dyPx.n - 1)) else null,
        heightBiasPx = if (stats.dyPx.n >= 1) stats.dyPx.mean else null,
        onTempo = stats.onTempo,
        fast = stats.fast,
        slow = stats.slow,
    )
