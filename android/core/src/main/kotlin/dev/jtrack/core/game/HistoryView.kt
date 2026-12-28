package dev.jtrack.core.game

import dev.jtrack.core.detect.jsRound
import dev.jtrack.core.util.jsToFixed
import kotlin.math.abs

/*
 * The history screen's logic (Android SPEC N7 slice 5), ported from the web app's `src/ui/historyView.ts`: which
 * rounds a filter keeps, the totals tiles, the charts' scales and points, and the table's cells. The Compose screen
 * only draws what is made here; `HistoryViewTest` checks every number against the web app's own rendering.
 */

/** How many of the newest rounds the table shows. */
const val SHOWN_ROUNDS = 30

/** The chart box the web app draws in (its SVG viewBox), also the box the golden file's points are for. */
const val CHART_WIDTH_PX = 320.0
const val CHART_HEIGHT_PX = 64.0
const val CHART_PAD_PX = 4.0

private const val PERCENT = 100.0
private const val CHART_FLAT = 1e-9
private const val CHART_MARGIN = 0.1
private val ALWAYS_BALLS = listOf(3, 4, 5)

/** Which rounds the history shows: a round length, ball count and pattern, each null for all. */
data class HistoryFilter(
    val lengthSec: Double? = null,
    val balls: Int? = null,
    val pattern: String? = null,
)

/** The rounds one app played (a record without an `app` is the web app's); the two apps' scores are not comparable. */
fun roundsOf(
    records: List<RoundRecord>,
    app: String,
): List<RoundRecord> = records.filter { (it.app ?: APP_WEB) == app }

/** The round lengths in the history, shortest first (untimed first). */
fun roundLengths(records: List<RoundRecord>): List<Double> = records.map { it.plannedSec }.distinct().sorted()

/** The ball counts in the history, fewest first; rounds saved before the count was kept have none. */
fun ballCounts(records: List<RoundRecord>): List<Int> = records.mapNotNull { it.balls }.distinct().sorted()

/** The rounds that pass the filter, in order. */
fun filterRounds(
    records: List<RoundRecord>,
    filter: HistoryFilter,
): List<RoundRecord> =
    records.filter {
        (filter.lengthSec == null || it.plannedSec == filter.lengthSec) &&
            (filter.balls == null || it.balls == filter.balls) &&
            (filter.pattern == null || it.pattern == filter.pattern)
    }

/** The filter without the choices that no round has any more (after an edit or a delete). */
fun usableFilter(
    all: List<RoundRecord>,
    filter: HistoryFilter,
): HistoryFilter =
    HistoryFilter(
        lengthSec = filter.lengthSec?.takeIf { it in roundLengths(all) },
        balls = filter.balls?.takeIf { it in ballCounts(all) },
        pattern = filter.pattern?.takeIf { it in patternsOf(all) },
    )

/** A round length as the menu words it: Untimed, or the clock. */
fun lengthLabel(plannedSec: Double): String = if (plannedSec == 0.0) "Untimed" else formatClock(plannedSec)

/** One button of a filter row: [apply] is the filter after pressing it. */
data class Choice(
    val text: String,
    val enabled: Boolean,
    val pressed: Boolean,
    val apply: HistoryFilter,
)

/** A filter row: Length, Balls or Pattern, its first choice being "All". */
data class ChoiceGroup(
    val title: String,
    val choices: List<Choice>,
)

/** The filter rows for the rounds; a row with nothing to choose from is left out. */
fun choiceGroups(
    all: List<RoundRecord>,
    filter: HistoryFilter,
): List<ChoiceGroup> {
    val groups = mutableListOf<ChoiceGroup>()
    val lengths = roundLengths(all)
    if (lengths.size > 1) {
        groups +=
            ChoiceGroup(
                "Length",
                listOf(Choice("All", true, filter.lengthSec == null, filter.copy(lengthSec = null))) +
                    lengths.map { Choice(lengthLabel(it), true, filter.lengthSec == it, filter.copy(lengthSec = it)) },
            )
    }
    val counts = ballCounts(all)
    if (counts.isNotEmpty()) {
        groups +=
            ChoiceGroup(
                "Balls",
                listOf(Choice("All", true, filter.balls == null, filter.copy(balls = null))) +
                    (ALWAYS_BALLS + counts).distinct().sorted().map {
                        Choice(it.toString(), it in counts, filter.balls == it, filter.copy(balls = it))
                    },
            )
    }
    val patterns = patternsOf(all)
    if (patterns.isNotEmpty()) {
        groups +=
            ChoiceGroup(
                "Pattern",
                listOf(Choice("All", true, filter.pattern == null, filter.copy(pattern = null))) +
                    patterns.map { Choice(it, true, filter.pattern == it, filter.copy(pattern = it)) },
            )
    }
    return groups
}

private fun pct(a: Double?): String = if (a == null) "–" else "${jsRound(a * PERCENT)}%"

private fun signed(n: Double): String = "${if (n >= 0) "+" else "−"}${jsRound(abs(n))}"

private fun fixed(
    v: Double?,
    digits: Int,
): String = if (v == null) "–" else jsToFixed(v, digits)

/** One tile of the totals row. */
data class Kpi(
    val value: String,
    val label: String,
    val note: String? = null,
)

/** The tile the Android screen leaves out ([appKpis]). */
internal const val DROPS_KPI_LABEL = "lowest drops per min"

/** The tile the Android screen fills from its own count of stops ([appKpis]). */
internal const val RUN_KPI_LABEL = "longest run"

/** The tiles about points, which the Android screen does not mix between the two kinds of points ([appKpis]). */
internal val POINTS_KPI_LABELS = setOf("best points", "average points", "last 5 rounds")

/** The totals tiles for the (filtered) rounds, oldest first; empty for none. */
fun historyKpis(records: List<RoundRecord>): List<Kpi> {
    val summary = summarizeHistory(records) ?: return emptyList()
    val analyzed = records.mapNotNull { it.analysis }
    val lowestDrops = analyzed.mapNotNull { it.dropsPerMin }.minOrNull()
    return listOf(
        Kpi(summary.rounds.toString(), "rounds"),
        Kpi(summary.bestPoints.toString(), "best points"),
        Kpi(jsRound(summary.meanPoints).toString(), "average points"),
        Kpi(pct(summary.meanAccuracy), "accuracy"),
        Kpi(
            jsRound(summary.recentPoints).toString(),
            "last 5 rounds",
            summary.pointsTrend?.let { "${signed(it)} vs before" } ?: "no trend yet",
        ),
        Kpi(analyzed.maxOfOrNull { it.longestRun }?.toString() ?: "–", RUN_KPI_LABEL),
        Kpi(fixed(lowestDrops, 1), DROPS_KPI_LABEL),
    )
}

/** The table's cells of a round after the date, as the web app words them (the last column holds the buttons). */
fun historyRowCells(r: RoundRecord): List<String> {
    val a = r.analysis
    return listOf(
        if (r.plannedSec == 0.0) {
            "${formatClock(jsRound(r.durationSec).toDouble())} (open)"
        } else {
            formatClock(r.plannedSec)
        },
        r.balls?.toString() ?: "–",
        r.pattern ?: "–",
        r.points.toString(),
        "${r.hits}/${r.throws} ${pct(accuracyOf(r))}",
        r.throws.toString(),
        r.bestStreak.toString(),
        a?.longestRun?.toString() ?: "–",
        fixed(a?.dropsPerMin, 1),
        fixed(a?.bpm, 0),
        fixed(a?.spreadTargetRadii, 2),
        fixed(a?.spreadOwnRadii, 2),
        r.metronome?.let { "${it.onTempo}/${r.throws} at ${it.bpm}" } ?: "–",
    )
}

/** The names of [historyRowCells], with what each means. */
val HISTORY_COLUMNS: List<Pair<String, String>> =
    listOf(
        "length" to "",
        "balls" to "How many balls were juggled",
        "pattern" to "What was juggled, from the Pattern field",
        "points" to "Points scored",
        "hit" to "Hits of the scored throws",
        "throws" to "Scored throws",
        "streak" to "Longest streak of hits",
        "run" to "Most throws in a row without a drop",
        "drops/min" to "Drops per minute (2 s without a throw)",
        "BPM" to "Throws per minute, not counting gaps",
        "spread" to "Typical distance of a peak from its target, in target radii",
        "own" to "How tightly the peaks cluster, in target radii, wherever the targets are",
        "on tempo" to "Throws on the metronome’s tempo",
    )

/** Whether some round has no analysis (saved before it existed): the screen says so under the table. */
fun hasOlderRounds(records: List<RoundRecord>): Boolean = records.any { it.analysis == null }

/** One line of a history chart: a value per round, oldest first; null where the round has none. */
data class ChartLine(
    val label: String,
    /** The second line of a chart is drawn in the second color. */
    val second: Boolean,
    val values: List<Double?>,
)

/** The scale shared by a chart's lines. */
data class ChartScale(
    val lo: Double,
    val hi: Double,
)

/**
 * The value range of the lines: from 0 when [fromZero] (so heights mean something), else the data's own range, a
 * little wider. Null without a value. A flat line gets a range around its value.
 */
fun chartScale(
    lines: List<ChartLine>,
    fromZero: Boolean,
): ChartScale? {
    val all = lines.flatMap { l -> l.values.filterNotNull() }
    if (all.isEmpty()) return null
    var lo = all.min()
    var hi = all.max()
    if (fromZero) lo = minOf(0.0, lo)
    if (hi - lo < CHART_FLAT) {
        hi = lo + 1
        if (!fromZero) lo -= 1
    } else if (!fromZero) {
        val pad = (hi - lo) * CHART_MARGIN
        lo -= pad
        hi += pad
    }
    return ChartScale(lo, hi)
}

/**
 * The line's values as chart coordinates, one per round (null where it has no value). Rounds are spread evenly left
 * to right: a round's place is its order, not its date.
 */
fun linePoints(
    values: List<Double?>,
    scale: ChartScale,
    widthPx: Double = CHART_WIDTH_PX,
    heightPx: Double = CHART_HEIGHT_PX,
    padPx: Double = CHART_PAD_PX,
): List<Pair<Double, Double>?> {
    val innerW = widthPx - 2 * padPx
    val innerH = heightPx - 2 * padPx
    return values.mapIndexed { i, v ->
        if (v == null) {
            null
        } else {
            val x = padPx + if (values.size == 1) innerW / 2 else (i.toDouble() / (values.size - 1)) * innerW
            x to padPx + innerH * (1 - (v - scale.lo) / (scale.hi - scale.lo))
        }
    }
}

/** What a chart plots, from the round's record. */
class ChartSpec(
    val title: String,
    /** What one unit is, shown after the latest value. */
    val unit: String,
    val digits: Int,
    val fromZero: Boolean,
    val lines: List<LineSpec>,
    /** A line at 0 (for changes). */
    val zeroLine: Boolean = false,
    val hint: String,
)

class LineSpec(
    val label: String,
    val second: Boolean = false,
    val pick: (RoundRecord) -> Double?,
)

private fun fromAnalysis(
    scale: Double = 1.0,
    key: (RoundAnalysis) -> Double?,
): (RoundRecord) -> Double? = { r -> r.analysis?.let(key)?.let { it * scale } }

/** The charts, in the order shown. */
val CHART_SPECS: List<ChartSpec> =
    listOf(
        ChartSpec(
            "Points",
            "",
            0,
            true,
            listOf(LineSpec("points") { it.points.toDouble() }),
            hint = "The round’s score. Compare rounds of the same length.",
        ),
        ChartSpec(
            "Accuracy",
            "%",
            0,
            true,
            listOf(LineSpec("hits") { r -> accuracyOf(r)?.let { PERCENT * it } }),
            hint = "Share of scored throws that hit a target.",
        ),
        ChartSpec(
            "Spread of peaks",
            " radii",
            2,
            true,
            listOf(
                LineSpec("from the target", false, fromAnalysis { it.spreadTargetRadii }),
                LineSpec("about their own center", true, fromAnalysis { it.spreadOwnRadii }),
            ),
            hint =
                "Lower is better. “From the target” is the typical distance of a peak from its target’s center. " +
                    "“About their own center” ignores the targets: it is how tightly the peaks cluster, " +
                    "wherever they are.",
        ),
        ChartSpec(
            "Peak height and width spread",
            " radii",
            2,
            true,
            listOf(
                LineSpec("height", false, fromAnalysis { it.heightSdRadii }),
                LineSpec("sideways", true, fromAnalysis { it.widthSdRadii }),
            ),
            hint = "The two parts of the own-center spread. Lower is steadier.",
        ),
        ChartSpec(
            "Longest run without a drop",
            " throws",
            0,
            true,
            listOf(
                LineSpec("longest", false, fromAnalysis { it.longestRun.toDouble() }),
                LineSpec("average", true, fromAnalysis { it.meanRun }),
            ),
            hint = "Throws in a row before a drop (2 s without a throw).",
        ),
        ChartSpec(
            "Drops per minute",
            " /min",
            1,
            true,
            listOf(LineSpec("drops", false, fromAnalysis { it.dropsPerMin })),
            hint = "Lower is better.",
        ),
        ChartSpec(
            "Time juggling",
            "%",
            0,
            true,
            listOf(LineSpec("not dropped", false, fromAnalysis(PERCENT) { it.activeFrac })),
            hint = "From the first throw to the end, the share not spent in a drop.",
        ),
        ChartSpec(
            "Throws",
            "",
            0,
            true,
            listOf(LineSpec("throws") { it.throws.toDouble() }),
            hint = "Scored throws in the round. Compare rounds of the same length.",
        ),
        ChartSpec(
            "Tempo",
            " BPM",
            0,
            false,
            listOf(LineSpec("average", false, fromAnalysis { it.bpm })),
            hint = "Throws per minute, counting only the gaps between throws (drops and pauses left out).",
        ),
        ChartSpec(
            "Beat steadiness",
            "%",
            0,
            true,
            listOf(LineSpec("gap variation", false, fromAnalysis { it.bpmSdPct })),
            hint = "How much the gap between throws varies, as a percent of the usual gap. Lower is steadier.",
        ),
        ChartSpec(
            "Change from start to end of the round",
            " points",
            1,
            false,
            listOf(LineSpec("accuracy (last third − first)", false, fromAnalysis(PERCENT) { it.accuracyChange })),
            zeroLine = true,
            hint =
                "Accuracy of the last third of the round minus the first third, in percentage points. " +
                    "Below 0 is fading.",
        ),
        ChartSpec(
            "Spread change over the round",
            " radii",
            2,
            false,
            listOf(LineSpec("spread (last third − first)", false, fromAnalysis { it.spreadChange })),
            zeroLine = true,
            hint = "Own-center spread of the last third minus the first. Above 0 is getting looser as you tire.",
        ),
    )

/** A chart ready to draw: its lines (a value per round), their scale and the texts under it. */
class HistoryChart(
    val spec: ChartSpec,
    val lines: List<ChartLine>,
    /** Null when no round has a value: the screen says "No rounds with this yet." */
    val scale: ChartScale?,
) {
    /** Each line's name and its latest value, as the legend words it. */
    val keys: List<String> =
        lines.map { line ->
            "${line.label} ${fixed(line.values.lastOrNull { it != null }, spec.digits)}${spec.unit}"
        }

    /** The scale's ends, as the legend words them. */
    val range: String = scale?.let { "${fixed(it.lo, spec.digits)}–${fixed(it.hi, spec.digits)}" } ?: ""

    /** Whether the zero line shows: the chart asks for it and 0 is inside the scale. */
    val showsZeroLine: Boolean = spec.zeroLine && scale != null && scale.lo < 0 && scale.hi > 0
}

/** The charts of the (filtered) rounds, oldest first. */
fun historyCharts(records: List<RoundRecord>): List<HistoryChart> =
    CHART_SPECS.map { spec ->
        val lines =
            spec.lines.map { l ->
                ChartLine(l.label, l.second, records.map { r -> l.pick(r)?.takeUnless { it.isNaN() } })
            }
        HistoryChart(spec, lines, chartScale(lines, spec.fromZero))
    }
