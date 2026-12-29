package dev.jtrack.core.game

import kotlin.math.max

/**
 * What is kept of a round that just ended: its record for the history and the detail its dashboard shows. Port of
 * `src/game/finishedRound.ts`. Pure.
 */
data class FinishedRound(
    val throws: List<RoundThrow>,
    val mode: ScoreMode,
    val mirrored: Boolean,
    val targets: TargetPair?,
    val frameWidthPx: Double,
    val frameHeightPx: Double,
    /** A data URL of the frame at the start of the round, or null. */
    val stillUrl: String?,
    val arcs: List<Arc>,
    val summary: StatsSummary,
    /** Wall clock; labels the record only, no physics uses it. */
    val endedAtMs: Long,
    /** How long it ran, and the length it was set to (0 for an untimed run). */
    val durationSec: Double,
    val plannedSec: Double,
    /** Seconds of footage it covered when it ended; the last throws may be a little later. */
    val footageSec: Double,
    /** The metronome's BPM, 0 for a round without it. */
    val bpm: Double = 0.0,
    /** The Pattern field, as typed. */
    val patternText: String = "",
    /** The ball count read from the ball colors. */
    val ballsSeen: Int,
    /** Set for a round with points by the distance in cm (SPEC N12). */
    val steadiness: RoundSteadiness? = null,
)

/** The record and the detail of [round], marked as played on this app ([app], [APP_ANDROID] by default). */
fun storedRound(
    round: FinishedRound,
    app: String = APP_ANDROID,
): StoredRound {
    val summary = round.summary
    val pattern = parsePattern(round.patternText)
    val endSec = max(1.0, max(round.footageSec, round.throws.maxOfOrNull { it.tSec } ?: 0.0))
    val record =
        RoundRecord(
            endedAtMs = round.endedAtMs,
            durationSec = round.durationSec,
            plannedSec = round.plannedSec,
            points = summary.totalScore,
            hits = summary.hits,
            throws = summary.scored,
            bestStreak = summary.bestStreak,
            metronome = metronomeOf(round),
            analysis = analyzeRound(round.throws, endSec),
            // A siteswap is certain; the colors can be misread.
            balls = siteswapBalls(pattern) ?: round.ballsSeen,
            pattern = pattern.ifEmpty { null },
            app = app,
            stops = roundStops(round.throws, endSec),
            steadiness = round.steadiness,
        )
    val detail =
        RoundDetail(
            throws = round.throws,
            endSec = endSec,
            mode = round.mode,
            mirrored = round.mirrored,
            targets = round.targets,
            frameWidthPx = round.frameWidthPx,
            frameHeightPx = round.frameHeightPx,
            stillUrl = round.stillUrl,
            arcs = round.arcs,
            summary = summary,
            metronomeBpm = round.bpm.takeIf { it > 0 },
        )
    return StoredRound(record, detail)
}

private fun metronomeOf(round: FinishedRound): MetronomeRecord? {
    if (round.bpm <= 0) return null
    val s = round.summary
    return MetronomeRecord(round.bpm.toInt(), s.onTempo, s.fast, s.slow)
}
