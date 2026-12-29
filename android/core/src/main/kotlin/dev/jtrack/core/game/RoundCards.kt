package dev.jtrack.core.game

import dev.jtrack.core.detect.jsRound

/*
 * What a round's card in the Android history says and draws: its texts, whether it is the best round of its kind, and
 * the small plot of its peaks. The app's own (the web shows a table). Pure: the Compose screen only draws it.
 */

/** The plot's size, and its two targets in it, in dp. */
const val THUMB_WIDTH = 96.0
const val THUMB_HEIGHT = 66.0
const val THUMB_TARGET_RADIUS = 13.0
const val THUMB_LEFT_X = 27.0
const val THUMB_RIGHT_X = THUMB_WIDTH - THUMB_LEFT_X
const val THUMB_CENTER_Y = THUMB_HEIGHT / 2

/** How far inside the plot's edge a peak beyond it is drawn. */
const val THUMB_EDGE = 3.0

/** One peak in the plot: its place, and the [side] on screen its target is on. */
data class ThumbDot(
    val x: Double,
    val y: Double,
    val side: Side,
)

/**
 * The round's peaks around their targets, as the player saw them. Offsets are in target radii, so rounds with targets
 * of different sizes or places compare. A peak too far out for the plot is put at its edge.
 */
fun thumbDots(
    throws: List<RoundThrow>,
    mirrored: Boolean,
): List<ThumbDot> =
    throws.map { t ->
        // "Out" is away from the center line, so only the side depends on the mirroring.
        val side = screenSide(t.side, mirrored)
        val out = t.outRadii * THUMB_TARGET_RADIUS
        val x = if (side == Side.LEFT) THUMB_LEFT_X - out else THUMB_RIGHT_X + out
        val y = THUMB_CENTER_Y - t.upRadii * THUMB_TARGET_RADIUS
        ThumbDot(
            x.coerceIn(THUMB_EDGE, THUMB_WIDTH - THUMB_EDGE),
            y.coerceIn(THUMB_EDGE, THUMB_HEIGHT - THUMB_EDGE),
            side,
        )
    }

/**
 * The rounds (by when they ended) with the most points of their kind: the same length, balls and pattern. Rounds with
 * points by the distance in cm ([RoundRecord.steadiness]) are kinds of their own. A kind needs two rounds to have a
 * best, and untimed rounds have none (a longer one scores more). The first to reach it keeps it.
 */
fun bestRounds(records: List<RoundRecord>): Set<Long> =
    records
        .filter { it.plannedSec > 0 }
        .groupBy { listOf(it.plannedSec, it.balls, it.pattern, it.steadiness != null) }
        .values
        .filter { it.size > 1 }
        .mapNotNull { kind -> kind.sortedBy { it.endedAtMs }.maxByOrNull { it.points } }
        .filter { it.points > 0 }
        .map { it.endedAtMs }
        .toSet()

/** The texts of a round's card, but for its date; those the round has no number for are null. */
data class RoundCardText(
    /** The share of hits, as "85%". */
    val hit: String?,
    /** How many throws were scored. */
    val throws: Int,
    /** Length, balls and pattern, then the stops and drops. */
    val what: String,
    /** The average tempo, as "123 BPM"; with the metronome, over its own: "123/120 BPM". */
    val tempo: String?,
)

fun roundCardText(r: RoundRecord): RoundCardText {
    val cells = historyRowCells(r)
    return RoundCardText(
        // The hit cell is "17/20 85%": the card keeps the share only.
        hit = cells[4].substringAfterLast(' ').takeIf { it != "–" },
        throws = r.throws,
        what =
            listOfNotNull(cells[0], r.balls?.let { "$it balls" }, r.pattern, r.stops?.let { stopsText(it.count) })
                .joinToString(" · "),
        tempo = r.analysis?.bpm?.let { "${jsRound(it)}${r.metronome?.let { m -> "/${m.bpm}" }.orEmpty()} BPM" },
    )
}

/** What was juggled in the round: the name of its pattern, else its ball count; null when neither was kept. */
fun juggledText(r: RoundRecord): String? = r.pattern ?: r.balls?.let { if (it == 1) "1 ball" else "$it balls" }
