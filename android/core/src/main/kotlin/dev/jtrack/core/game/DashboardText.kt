package dev.jtrack.core.game

import dev.jtrack.core.detect.jsRound
import dev.jtrack.core.util.jsNumberToString
import dev.jtrack.core.util.jsToFixed

// The dashboard's numbers as text blocks. Port of `src/ui/dashboard/metricsView.ts` (without the DOM): the same
// blocks, rows and wording, so the two apps show the same numbers for the same throws.

/** One part of a [MetricsBlock]. */
sealed interface BlockPart {
    /** The big numbers in a row ("74 points"). */
    data class Stats(
        val items: List<String>,
    ) : BlockPart

    /** A line of text; a [note] is the small explanation under a table. */
    data class Line(
        val text: String,
        val note: Boolean = false,
    ) : BlockPart

    /** A table: a header row and rows whose first cell is the row's label. */
    data class Table(
        val head: List<String>,
        val rows: List<List<String>>,
    ) : BlockPart
}

data class MetricsBlock(
    val title: String,
    val parts: List<BlockPart>,
)

/** What the dashboard's numbers are worked out from. */
class MetricsInput(
    val throws: List<RoundThrow>,
    endSec: Double,
    /** How long the round ran on the clock, in seconds. */
    val durationSec: Double,
    val plannedSec: Double,
    val summary: StatsSummary,
    val mode: ScoreMode,
    val mirrored: Boolean,
    /** The saved rounds from before this one, from the same app, oldest first. */
    val earlier: List<RoundRecord>,
    val metronomeBpm: Double? = null,
    /** Set for a round with points by the distance in cm (SPEC N12). */
    val steadiness: RoundSteadiness? = null,
) {
    /** The round's length for the thirds and the drops: at least a second, and to the last throw. */
    val endSec: Double = maxOf(1.0, endSec, throws.maxOfOrNull { it.tSec } ?: 0.0)
}

private fun percent(v: Double?) = if (v == null) "–" else "${jsToFixed(100 * v, 0)}%"

private fun whole(v: Double?) = if (v == null) "–" else jsToFixed(v, 0)

private fun radii(v: Double?) = if (v == null) "–" else "±${jsToFixed(v, 2)}"

/** The change from [before] to [now] as a signed number, empty when either is missing. */
fun changeText(
    now: Double?,
    before: Double?,
    scale: Double = 1.0,
    unit: String = "",
): String {
    if (now == null || before == null) return ""
    val d = jsRound((now - before) * scale)
    val sign =
        if (d > 0) {
            "+"
        } else if (d < 0) {
            "\u2212"
        } else {
            "\u00b1"
        }
    return "$sign${kotlin.math.abs(d)}$unit"
}

private fun note(text: String) = BlockPart.Line(text, note = true)

/** Where the points of a round with a multiplier come from; the web's rounds have no such block. */
private fun pointsBlock(
    s: StatsSummary,
    steadiness: RoundSteadiness,
): MetricsBlock {
    val plain = s.left.score + s.right.score
    return MetricsBlock(
        "Points",
        listOf(
            BlockPart.Table(
                listOf("", ""),
                listOf(
                    listOf("from the throws", "$plain"),
                    listOf("from 2x and 4x", "${s.totalScore - plain}"),
                    listOf("total", "${s.totalScore}"),
                    listOf("longest nonstop", formatClock(jsRound(steadiness.nonstopSec).toDouble())),
                    listOf("spread", steadiness.spreadCm?.let { "\u00b1${jsToFixed(it, 1)} cm" } ?: "–"),
                ),
            ),
            note("Points go by the distance from the target's center in cm, whatever the target's size."),
        ),
    )
}

private fun scoreBlock(i: MetricsInput): MetricsBlock {
    val s = i.summary
    val sides = listOf(screenSide(Side.LEFT, i.mirrored), screenSide(Side.RIGHT, i.mirrored))
    val (left, right) = sides.map { if (it == Side.LEFT) s.left else s.right }
    val value = if (i.mode == ScoreMode.HITS) s.hits else s.totalScore
    val stops = stopsText(roundStops(i.throws, i.endSec).count)
    val unit = if (i.mode == ScoreMode.HITS) "hits" else "points"

    fun meanScore(side: SideSummary) = if (side.scored > 0) side.score.toDouble() / side.scored else null
    return MetricsBlock(
        "Accuracy and score",
        listOf(
            BlockPart.Stats(listOf("$value $unit", "${s.scored} throws", stops)),
            BlockPart.Line("${formatClock(jsRound(i.durationSec).toDouble())} · best streak ${s.bestStreak}"),
            BlockPart.Table(
                listOf("", "all", "left", "right"),
                listOf(
                    listOf("throws", "${s.scored}", "${left.scored}", "${right.scored}"),
                    listOf("hits", "${s.hits}", "${left.hits}", "${right.hits}"),
                    listOf("accuracy", percent(s.accuracy), percent(left.accuracy), percent(right.accuracy)),
                    listOf("points", "${s.totalScore}", "${left.score}", "${right.score}"),
                    listOf("mean score", whole(s.meanScore), whole(meanScore(left)), whole(meanScore(right))),
                ),
            ),
        ),
    )
}

private fun metronomeBlock(
    i: MetricsInput,
    bpm: Double,
): MetricsBlock {
    val m = metronomeMetrics(i.throws.map { it.tSec }.sorted(), bpm)
    val s = i.summary
    val error = m.errorPct?.let { "${if (it > 0) "+" else ""}${jsToFixed(it, 1)}%" } ?: "–"
    val steadiness = m.variation?.let { "${jsToFixed(100 * it, 0)}% gap variation" } ?: "–"
    return MetricsBlock(
        "Metronome",
        listOf(
            BlockPart.Table(
                listOf("", ""),
                listOf(
                    listOf("metronome", "${jsNumberToString(bpm)} BPM"),
                    listOf("your average", whole(m.averageBpm)),
                    listOf("off by", error),
                    listOf("steadiness", steadiness),
                    listOf("on tempo", "${s.onTempo} throws (${percent(m.onTempoShare)})"),
                    listOf("fast · slow", "${s.fast} · ${s.slow}"),
                ),
            ),
            note("On tempo: the last 6 beats within 5% of the metronome and even."),
        ),
    )
}

private fun tempoBlock(tempo: Tempo): MetricsBlock {
    val min = tempo.minBpm
    val max = tempo.maxBpm
    val range = if (min == null || max == null) "–" else "${jsToFixed(min, 0)}–${jsToFixed(max, 0)}"
    return MetricsBlock(
        "Tempo (a peak is a beat)",
        listOf(
            BlockPart.Table(
                listOf("", "BPM"),
                listOf(listOf("average", whole(tempo.averageBpm)), listOf("range", range)),
            ),
            note("Pauses and drops are left out."),
        ),
    )
}

private fun spreadBlock(i: MetricsInput): MetricsBlock {
    val (left, right) =
        listOf(Side.LEFT, Side.RIGHT).map { sideSpread(i.throws, screenSide(it, i.mirrored)) }
    return MetricsBlock(
        "Consistency (spread, target radii)",
        listOf(
            BlockPart.Table(
                listOf("", "left", "right"),
                listOf(
                    listOf("height", radii(left.upRadii), radii(right.upRadii)),
                    listOf("sideways", radii(left.outRadii), radii(right.outRadii)),
                ),
            ),
            note("Smaller is tighter."),
        ),
    )
}

private fun changeBlock(i: MetricsInput): MetricsBlock {
    val thirds = firstAndLastThird(i.throws, i.endSec)
    val first = thirds.first
    val last = thirds.last
    val table =
        BlockPart.Table(
            listOf("", "first third", "last third", "change"),
            listOf(
                listOf("throws", "${first.throws}", "${last.throws}", ""),
                listOf(
                    "accuracy",
                    percent(first.accuracy),
                    percent(last.accuracy),
                    changeText(last.accuracy, first.accuracy, 100.0, " pts"),
                ),
                listOf(
                    "mean score",
                    whole(first.meanScore),
                    whole(last.meanScore),
                    changeText(last.meanScore, first.meanScore),
                ),
                listOf("spread", radii(first.spreadRadii), radii(last.spreadRadii), ""),
            ),
        )
    val s = i.summary
    val previous = previousRounds(i.earlier, i.plannedSec, i.durationSec, inCm = i.steadiness != null)
    if (previous == null) {
        return MetricsBlock("Change over time", listOf(table, note("No earlier round of this length to compare with.")))
    }
    val rows =
        mutableListOf(
            listOf(
                "accuracy",
                percent(s.accuracy),
                percent(previous.accuracy),
                changeText(s.accuracy, previous.accuracy, 100.0, " pts"),
            ),
            listOf(
                "mean score",
                whole(s.meanScore),
                whole(previous.meanScore),
                changeText(s.meanScore, previous.meanScore),
            ),
            listOf(
                "best streak",
                "${s.bestStreak}",
                jsToFixed(previous.bestStreak, 1),
                changeText(s.bestStreak.toDouble(), previous.bestStreak),
            ),
        )
    previous.points?.let {
        rows.add(0, listOf("points", "${s.totalScore}", whole(it), changeText(s.totalScore.toDouble(), it)))
    }
    val of = if (previous.rounds == 1) "1 earlier round" else "${previous.rounds} earlier rounds"
    return MetricsBlock(
        "Change over time",
        listOf(
            table,
            note("Against the average of $of of this length:"),
            BlockPart.Table(listOf("", "this", "earlier", "change"), rows),
        ),
    )
}

/** The dashboard's blocks, in the order the web app shows them. */
fun metricsBlocks(i: MetricsInput): List<MetricsBlock> =
    listOfNotNull(
        scoreBlock(i),
        i.steadiness?.let { pointsBlock(i.summary, it) },
        i.metronomeBpm?.let { metronomeBlock(i, it) },
        tempoBlock(tempoOf(i.throws)),
        spreadBlock(i),
        changeBlock(i),
    )
