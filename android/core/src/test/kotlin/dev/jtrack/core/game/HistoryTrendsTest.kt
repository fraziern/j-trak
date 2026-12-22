package dev.jtrack.core.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class HistoryTrendsTest {
    private fun round(
        at: String,
        sec: Double = 60.0,
        analysis: RoundAnalysis? = null,
    ) = RoundRecord(Instant.parse(at).toEpochMilli(), sec, sec, 100, 5, 10, 3, analysis = analysis)

    private fun analysis(own: Double?): RoundAnalysis {
        val none: Double? = null
        return RoundAnalysis(9.0, own, none, none, 1, 1.5, 8, 4.0, 180.0, 12.0, 0.9, none, none)
    }

    @Test
    fun theTrendIsTheMeanOfTheLastFiveRoundsWithAValue() {
        val values = listOf(1.0, 2.0, null, 3.0, 4.0, 5.0, 6.0)
        assertEquals(listOf(null, null, null, 2.0, 2.5, 3.0, 4.0), rollingMean(values))
    }

    @Test
    fun twoRoundsHaveNoTrend() {
        assertEquals(listOf(null, null), rollingMean(listOf(1.0, 2.0)))
        val chart = trendCharts(List(2) { round("2026-12-20T12:00:00Z") }, setOf(HistoryChartId.ACCURACY)).single()
        assertEquals("average of last 5: –  (0–50)", chart.legend)
    }

    @Test
    fun fourChartsShowByDefault() {
        assertEquals(
            listOf(HistoryChartId.SPREAD, HistoryChartId.DROPS, HistoryChartId.ACCURACY, HistoryChartId.PRACTICE),
            DEFAULT_HISTORY_CHARTS.toList(),
        )
    }

    @Test
    fun everyLineChartHasAWebSpecAndComesInOrder() {
        val rounds = List(3) { round("2026-12-20T12:00:00Z", analysis = analysis(0.4)) }
        val charts = trendCharts(rounds, HistoryChartId.entries.toSet())
        assertEquals(HistoryChartId.entries - HistoryChartId.PRACTICE, charts.map { it.id })
        assertEquals(
            listOf("0.40 radii", "1.5 /min", "50%", "180 BPM", "8 throws", "12%"),
            charts.map { it.text(it.trend.last()) },
        )
    }

    @Test
    fun spreadIsAboutThePeaksOwnCenterAndSkipsRoundsWithoutIt() {
        val rounds =
            listOf(
                round("2026-12-20T12:00:00Z"),
                round("2026-12-20T12:01:00Z", analysis = analysis(null)),
                round("2026-12-20T12:02:00Z", analysis = analysis(0.5)),
            )
        assertEquals(listOf(null, null, 0.5), trendCharts(rounds, setOf(HistoryChartId.SPREAD)).single().values)
        assertNull(trendCharts(rounds.take(2), setOf(HistoryChartId.SPREAD)).single().scale)
    }

    @Test
    fun aRoundCountsForItsLocalDay() {
        val rounds =
            listOf(
                round("2026-12-20T04:30:00Z"),
                round("2026-12-20T05:30:00Z", 90.0),
                round("2026-12-20T18:00:00Z", 30.0),
            )
        val newYork = practiceDays(rounds, ZoneId.of("America/New_York"))
        assertEquals(PracticeDay(1.0, 1), newYork[LocalDate.of(2026, 12, 19)])
        assertEquals(PracticeDay(2.0, 2), newYork[LocalDate.of(2026, 12, 20)])
        assertEquals(setOf(LocalDate.of(2026, 12, 20)), practiceDays(rounds, ZoneOffset.UTC).keys)
    }

    @Test
    fun levelsStepAtTheirMinutes() {
        val minutes = listOf(0.1, 1.99, 2.0, 4.99, 5.0, 9.99, 10.0, 90.0)
        assertEquals(listOf(1, 1, 2, 2, 3, 3, 4, 4), minutes.map { practiceLevel(PracticeDay(it, 1)) })
        assertEquals(0, practiceLevel(null))
        assertEquals(5, PRACTICE_LEVELS.size)
    }

    @Test
    fun columnsAreRunsOfDaysEndingWithToday() {
        val today = LocalDate.of(2026, 12, 20)
        val columns = calendarColumns(today, 4, 3)
        assertEquals(4, columns.size)
        assertTrue(columns.all { it.size == 3 })
        assertEquals(today.minusDays(11), columns.first().first())
        assertEquals(today, columns.last().last())
        assertEquals((11L downTo 0L).map { today.minusDays(it) }, columns.flatten())
    }

    @Test
    fun theSummaryCoversThirtyDaysWithToday() {
        val today = LocalDate.of(2026, 12, 20)
        val days =
            mapOf(
                today to PracticeDay(3.0, 2),
                today.minusDays(29) to PracticeDay(4.0, 1),
                today.minusDays(30) to PracticeDay(50.0, 1),
                today.plusDays(1) to PracticeDay(60.0, 1),
            )
        assertEquals("2 of the last 30 days · 7 min", practiceSummary(days, today))
        assertEquals("0 of the last 30 days · 0 min", practiceSummary(emptyMap(), today))
        assertEquals("1 of the last 30 days · under 1 min", practiceSummary(mapOf(today to PracticeDay(0.5, 1)), today))
    }

    // The columns of historyRowCells: length, balls, pattern, points, hit, throws, streak, run, drops/min, BPM,
    // spread, own, on tempo.
    private fun cells(
        dropsPerMin: String,
        own: String,
    ) = listOf("1:00", "3", "cascade", "42", "17/20 85%", "20", "9", "14", dropsPerMin, "96", "0.61", own, "–")

    @Test
    fun aRoundCardsNumbersArePointsHitsDropsAndSpread() {
        assertEquals("42 pts · 85% hit · 0.5 drops/min · spread 0.42", roundCardNumbers(cells("0.5", "0.42")))
        // An older round without analysis leaves out what it lacks.
        assertEquals("42 pts · 85% hit", roundCardNumbers(cells("–", "–")))
        val noThrows = cells("–", "–").toMutableList().apply { this[4] = "0/0 –" }
        assertEquals("0 pts", roundCardNumbers(noThrows.apply { this[3] = "0" }))
    }
}
