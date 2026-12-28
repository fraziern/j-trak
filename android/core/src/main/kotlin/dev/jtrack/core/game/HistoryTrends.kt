package dev.jtrack.core.game

import dev.jtrack.core.util.jsToFixed
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/*
 * The Android app's own charts of the history: a few of the web's charts with a trend over the rounds, and the practice
 * calendar. `HistoryView.kt` stays the port of the web's screen (checked against it); this takes its chart specs and
 * adds what the web does not have. Pure: today and the time zone are given.
 */

/** A chart of the history screen that can be switched on and off, in the order shown. */
enum class HistoryChartId(
    val title: String,
    val onByDefault: Boolean,
    /** The web chart it is made from. */
    val specTitle: String = title,
) {
    POINTS("Points", true),
    SPREAD("Spread of peaks", true),
    ACCURACY("Accuracy", true),
    PRACTICE("Practice calendar", true),
    TEMPO("Tempo", false),
    LONGEST_RUN("Longest run without a stop", false, "Longest run without a drop"),
    BEAT("Beat steadiness", false),
}

/** The charts shown until the player chooses others. */
val DEFAULT_HISTORY_CHARTS: Set<HistoryChartId> = HistoryChartId.entries.filter { it.onByDefault }.toSet()

/**
 * The totals tiles the app shows: the web's without the drops per minute, and with the longest run ended by a stop
 * ([STOP_SEC]), as on the cards. The points tiles are of the rounds with points in cm once there is one: the older
 * points do not compare with them.
 */
fun appKpis(records: List<RoundRecord>): List<Kpi> {
    val longestRun = records.mapNotNull { it.stops?.longestRun }.maxOrNull()
    val inCm = historyKpis(records.filter { it.steadiness != null }).associateBy { it.label }
    return historyKpis(records).filter { it.label != DROPS_KPI_LABEL }.map { kpi ->
        when (kpi.label) {
            RUN_KPI_LABEL -> kpi.copy(value = longestRun?.toString() ?: "–")
            in POINTS_KPI_LABELS -> inCm[kpi.label] ?: kpi
            else -> kpi
        }
    }
}

/** How many rounds with a value the trend needs before it is drawn. */
const val TREND_MIN_ROUNDS = 3

/**
 * For each round the mean of the newest [window] values up to it, over the rounds that have one. Null for a round
 * without a value, and until there are [minCount].
 */
fun rollingMean(
    values: List<Double?>,
    window: Int = TREND_WINDOW,
    minCount: Int = TREND_MIN_ROUNDS,
): List<Double?> {
    val recent = ArrayDeque<Double>()
    return values.map { v ->
        if (v == null) {
            null
        } else {
            recent.addLast(v)
            if (recent.size > window) recent.removeFirst()
            if (recent.size < minCount) null else recent.average()
        }
    }
}

/** One line chart of the history screen: a value per round (oldest first) and the trend over them. */
class TrendChart(
    val id: HistoryChartId,
    val hint: String,
    private val unit: String,
    private val digits: Int,
    val values: List<Double?>,
    val trend: List<Double?>,
    /** Null when no round has a value: the screen says "No rounds with this yet." */
    val scale: ChartScale?,
) {
    fun text(v: Double?): String = if (v == null) "–" else jsToFixed(v, digits) + unit

    /** The newest trend value, and the range of the chart. */
    val legend: String =
        "average of last $TREND_WINDOW: ${text(trend.lastOrNull { it != null })}" +
            scale?.let { "  (${jsToFixed(it.lo, digits)}–${jsToFixed(it.hi, digits)})" }.orEmpty()
}

private const val RUN_HINT = "Throws in a row before a drop or a pause ($STOP_SEC s without a throw)."
private const val POINTS_HINT =
    "Compare rounds of the same length, balls and pattern. Rounds with the older points are left out."
private const val OWN_SPREAD_HINT = "How tightly the peaks cluster, wherever the targets are. Lower is better."

/** The line charts among [ids], for the (filtered) rounds, oldest first. */
fun trendCharts(
    records: List<RoundRecord>,
    ids: Set<HistoryChartId>,
): List<TrendChart> =
    HistoryChartId.entries.filter { it in ids && it != HistoryChartId.PRACTICE }.map { id ->
        val spec = CHART_SPECS.first { it.title == id.specTitle }
        // Spread shows consistency alone: the peaks about their own center, not their distance from the targets.
        val line = if (id == HistoryChartId.SPREAD) spec.lines.last() else spec.lines.first()
        val pick: (RoundRecord) -> Double? =
            when (id) {
                HistoryChartId.POINTS -> { r -> r.points.toDouble().takeIf { r.steadiness != null } }
                HistoryChartId.LONGEST_RUN -> { r -> r.stops?.longestRun?.toDouble() }
                else -> line.pick
            }
        val values = records.map { r -> pick(r)?.takeUnless { it.isNaN() } }
        TrendChart(
            id,
            when (id) {
                HistoryChartId.POINTS -> POINTS_HINT
                HistoryChartId.SPREAD -> OWN_SPREAD_HINT
                HistoryChartId.LONGEST_RUN -> RUN_HINT
                else -> spec.hint
            },
            spec.unit,
            spec.digits,
            values,
            rollingMean(values),
            // The trend is a mean of the values, so it is always inside their range.
            chartScale(listOf(ChartLine(line.label, false, values)), spec.fromZero),
        )
    }

/** What was practiced on one day. */
data class PracticeDay(
    val minutes: Double,
    val rounds: Int,
)

private const val SEC_PER_MIN = 60.0

/** The practice of each day that had a round; a round counts for the day it ended, in [zone]. */
fun practiceDays(
    records: List<RoundRecord>,
    zone: ZoneId,
): Map<LocalDate, PracticeDay> =
    records
        .groupBy { Instant.ofEpochMilli(it.endedAtMs).atZone(zone).toLocalDate() }
        .mapValues { (_, rounds) -> PracticeDay(rounds.sumOf { it.durationSec } / SEC_PER_MIN, rounds.size) }

/** The least minutes of calendar levels 2, 3 and 4; level 1 is any practice, 0 is none. */
private val LEVEL_MIN_MINUTES = listOf(2.0, 5.0, 10.0)

/** What each calendar level means, 0 to 4, in minutes. */
val PRACTICE_LEVELS: List<String> = listOf("none", "under 2", "2–5", "5–10", "10+ min")

/** The calendar's color step for a day, 0 (no practice) to 4. */
fun practiceLevel(day: PracticeDay?): Int {
    if (day == null) return 0
    return 1 + LEVEL_MIN_MINUTES.count { day.minutes >= it }
}

/**
 * The calendar's columns, oldest first: [rows] days each, read top to bottom, with today the last day of the last
 * column. They are runs of days, not weeks, so the calendar stays short.
 */
fun calendarColumns(
    today: LocalDate,
    columns: Int,
    rows: Int,
): List<List<LocalDate>> {
    val first = today.minusDays(columns.toLong() * rows - 1)
    return (0 until columns).map { c -> (0 until rows).map { r -> first.plusDays(c.toLong() * rows + r) } }
}

/** How many days the calendar's summary looks back over, today included. */
const val SUMMARY_DAYS = 30

/** How regular the practice was lately: "12 of the last 30 days · 84 min". */
fun practiceSummary(
    days: Map<LocalDate, PracticeDay>,
    today: LocalDate,
): String {
    val recent = days.filterKeys { it <= today && ChronoUnit.DAYS.between(it, today) < SUMMARY_DAYS }.values
    return "${recent.size} of the last $SUMMARY_DAYS days · ${minutesText(recent.sumOf { it.minutes })}"
}

/** Minutes as the calendar words them; a short practice is not "0 min". */
fun minutesText(minutes: Double): String {
    val short = minutes > 0 && minutes < 1
    return if (short) "under 1 min" else "${jsToFixed(minutes, 0)} min"
}
