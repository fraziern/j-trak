package dev.jtrack.core.game

import dev.jtrack.core.detect.jsRound
import dev.jtrack.core.util.jsNumberToString
import dev.jtrack.core.util.jsToFixed
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

// The data of the dashboard's time-series charts: each circle's offsets from its target center, and the tempo, on one
// time axis. Port of the data half of `src/ui/dashboard/seriesView.ts` (the drawing is the app's).

/** A circle's line also breaks after this long without a throw to it. */
private const val LINE_BREAK_SEC = 4.0

/** Which line of a chart, for its color. */
enum class SeriesKind { LEFT, RIGHT, UP, OUT, BPM }

/** A horizontal line of a chart: the middle one, or a dashed edge. */
enum class RuleKind { CENTER, EDGE }

class SeriesPoint(
    val tSec: Double,
    val value: Double,
    /** A new number starts a new line. */
    val run: Int,
    /** What a tap on the point says. */
    val title: String,
)

class SeriesLine(
    val kind: SeriesKind,
    val points: List<SeriesPoint>,
)

class ChartRule(
    val at: Double,
    /** Empty for none. */
    val label: String,
    val kind: RuleKind,
)

class Chart(
    val label: String,
    val series: List<SeriesLine>,
    val yMin: Double,
    val yMax: Double,
    val rules: List<ChartRule>,
    val empty: String,
)

/** How the offset charts are split: a chart per direction (a line per side) or a chart per side. */
enum class SeriesSplit { DIRECTION, SIDE }

fun offsetPoints(
    throws: List<RoundThrow>,
    value: (RoundThrow) -> Double,
    leftSide: Side,
    drops: List<Period> = emptyList(),
): List<SeriesPoint> {
    var run = 0
    var last: RoundThrow? = null
    return throws.sortedBy { it.tSec }.map { t ->
        last?.let { previous ->
            val from = previous.tSec
            val dropped = drops.any { it.fromSec >= from && it.fromSec < t.tSec }
            if (dropped || t.segment != previous.segment || t.tSec - from > LINE_BREAK_SEC) run++
        }
        last = t
        val outcome = if (t.hit) "hit" else "miss"
        SeriesPoint(t.tSec, value(t), run, "${formatClock(floor(t.tSec))} · $outcome · ${offsetText(t, leftSide)}")
    }
}

private val OFFSET_RULES =
    listOf(
        ChartRule(0.0, "0", RuleKind.CENTER),
        ChartRule(1.0, "+1", RuleKind.EDGE),
        ChartRule(-1.0, "\u22121", RuleKind.EDGE),
    )

/**
 * The offset charts of a round. [sides] are the video-space side of the circle drawn on the left, and of the one on
 * the right.
 */
fun offsetCharts(
    throws: List<RoundThrow>,
    sides: List<Side>,
    drops: List<Period>,
    split: SeriesSplit,
): List<Chart> {
    val extent = offsetExtent(throws.flatMap { listOf(it.upRadii, it.outRadii) })
    val own = sides.map { side -> throws.filter { it.side == side } }
    val leftSide = sides[0]

    fun right(t: RoundThrow) = rightRadii(t, leftSide)

    fun chart(
        label: String,
        series: List<SeriesLine>,
    ) = Chart(label, series, -extent, extent, OFFSET_RULES, "no throws")
    if (split == SeriesSplit.DIRECTION) {
        val kinds = listOf(SeriesKind.LEFT, SeriesKind.RIGHT)
        return listOf(
            "Height (+ above target)" to { t: RoundThrow -> t.upRadii },
            "Sideways (+ right, \u2212 left)" to { t: RoundThrow -> right(t) },
        ).map { (label, value) ->
            chart(label, own.mapIndexed { i, mine -> SeriesLine(kinds[i], offsetPoints(mine, value, leftSide, drops)) })
        }
    }
    return own.mapIndexed { i, mine ->
        chart(
            if (i == 0) "Left circle" else "Right circle",
            listOf(
                SeriesLine(SeriesKind.UP, offsetPoints(mine, { it.upRadii }, leftSide, drops)),
                SeriesLine(SeriesKind.OUT, offsetPoints(mine, { right(it) }, leftSide, drops)),
            ),
        )
    }
}

private const val BPM_STEP = 10.0
private const val MIN_BPM_SPAN = 20.0

/** The tempo chart; [metronomeBpm] adds the metronome's line and the band around it that counts as on tempo. */
fun tempoChart(
    tempo: Tempo,
    metronomeBpm: Double?,
): Chart {
    val low = min(tempo.minBpm ?: Double.POSITIVE_INFINITY, metronomeBpm ?: Double.POSITIVE_INFINITY)
    val high = max(tempo.maxBpm ?: 0.0, metronomeBpm ?: 0.0)
    val yMin = floor(((if (low.isFinite()) low else 0.0) * 0.9) / BPM_STEP) * BPM_STEP
    val yMax = max(yMin + MIN_BPM_SPAN, ceil((high * 1.1) / BPM_STEP) * BPM_STEP)
    val rules = ArrayList<ChartRule>()
    if (tempo.series.isNotEmpty()) {
        rules += ChartRule(yMin, jsNumberToString(yMin), RuleKind.EDGE)
        rules += ChartRule(yMax, jsNumberToString(yMax), RuleKind.EDGE)
    }
    if (metronomeBpm != null) {
        rules += ChartRule(metronomeBpm * (1 - ON_TEMPO_TOLERANCE), "", RuleKind.EDGE)
        rules += ChartRule(metronomeBpm * (1 + ON_TEMPO_TOLERANCE), "", RuleKind.EDGE)
        rules += ChartRule(metronomeBpm, "${jsNumberToString(metronomeBpm)} metronome", RuleKind.CENTER)
    }
    val average = tempo.averageBpm
    if (tempo.series.isNotEmpty() && average != null) {
        rules += ChartRule(average, jsRound(average).toString(), RuleKind.CENTER)
    }
    val points =
        tempo.series.map {
            SeriesPoint(it.tSec, it.bpm, it.run, "${formatClock(floor(it.tSec))} · ${jsToFixed(it.bpm, 0)} BPM")
        }
    return Chart(
        "Tempo (BPM)",
        listOf(SeriesLine(SeriesKind.BPM, points)),
        yMin,
        yMax,
        rules,
        "not enough throws in a row for a tempo line",
    )
}
