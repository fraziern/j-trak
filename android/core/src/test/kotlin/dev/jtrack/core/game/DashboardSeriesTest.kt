package dev.jtrack.core.game

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The time-series charts against the web app's own (`offsetCharts` and `tempoChart`, in
 * `shared/golden/dashboard-metrics.json`), and the line-breaking rules translated from `views.test.ts`.
 */
class DashboardSeriesTest {
    private val file =
        Json.parseToJsonElement(File("../../shared/golden/dashboard-metrics.json").readText()) as JsonObject
    private val cases = file["cases"] as JsonArray

    private fun str(v: Any?) = (v as JsonPrimitive).content

    private val kinds =
        mapOf(
            "dash-left" to SeriesKind.LEFT,
            "dash-right" to SeriesKind.RIGHT,
            "dash-up" to SeriesKind.UP,
            "dash-out" to SeriesKind.OUT,
            "dash-bpm" to SeriesKind.BPM,
        )

    private fun assertChart(
        where: String,
        expected: JsonObject,
        actual: Chart,
    ) {
        assertEquals(where, str(expected["label"]), actual.label)
        assertEquals(where, (expected["yMin"] as JsonPrimitive).double, actual.yMin, 1e-9)
        assertEquals(where, (expected["yMax"] as JsonPrimitive).double, actual.yMax, 1e-9)
        assertEquals(where, str(expected["empty"]), actual.empty)
        val rules = expected["rules"] as JsonArray
        assertEquals("$where rules", rules.size, actual.rules.size)
        rules.zip(actual.rules).forEach { (e, a) ->
            val o = e as JsonObject
            assertEquals((o["at"] as JsonPrimitive).double, a.at, 1e-9)
            assertEquals(str(o["label"]), a.label)
            assertEquals(if (str(o["className"]) == "dash-center") RuleKind.CENTER else RuleKind.EDGE, a.kind)
        }
        val series = expected["series"] as JsonArray
        assertEquals("$where series", series.size, actual.series.size)
        series.zip(actual.series).forEach { (e, a) ->
            val o = e as JsonObject
            assertEquals(kinds[str(o["className"])], a.kind)
            val points = o["points"] as JsonArray
            assertEquals("$where points", points.size, a.points.size)
            points.zip(a.points).forEach { (pe, pa) ->
                val p = pe as JsonObject
                assertEquals((p["tSec"] as JsonPrimitive).double, pa.tSec, 1e-9)
                assertEquals((p["value"] as JsonPrimitive).double, pa.value, 1e-9)
                assertEquals((p["run"] as JsonPrimitive).int, pa.run)
                assertEquals(str(p["title"]), pa.title)
            }
        }
    }

    @Test
    fun everyChartMatchesTheWebApp() {
        for (case in cases) {
            val c = case as JsonObject
            val name = str(c["name"])
            val input = c["input"] as JsonObject
            val throws = (input["throws"] as JsonArray).map { parseThrow(it) ?: error("bad throw") }
            val mirrored = (input["mirrored"] as JsonPrimitive).content == "true"
            val sides = listOf(screenSide(Side.LEFT, mirrored), screenSide(Side.RIGHT, mirrored))
            val endSec = maxOf(1.0, (input["endSec"] as JsonPrimitive).double, throws.maxOfOrNull { it.tSec } ?: 0.0)
            val drops = dropPeriods(throws.map { it.tSec }, endSec)
            val bpm = (input["metronomeBpm"] as? JsonPrimitive)?.double
            val charts = c["charts"] as JsonObject
            for ((key, split) in listOf("direction" to SeriesSplit.DIRECTION, "side" to SeriesSplit.SIDE)) {
                val expected = charts[key] as JsonArray
                val actual = offsetCharts(throws, sides, drops, split)
                assertEquals("$name $key", expected.size, actual.size)
                expected.zip(actual).forEachIndexed { i, (e, a) -> assertChart("$name $key $i", e as JsonObject, a) }
            }
            assertChart("$name tempo", charts["tempo"] as JsonObject, tempoChart(tempoOf(throws), bpm))
        }
    }

    private fun at(
        tSec: Double,
        segment: Int = 0,
    ) = RoundThrow(tSec, segment, Side.LEFT, true, 50, 0.0, 0.0, tSec, 0.0)

    @Test
    fun aLineBreaksAtALongGapAndAtALoop() {
        val throws = listOf(at(2.0), at(1.0), at(9.0), at(10.0, 1), at(11.0, 1))
        val points = offsetPoints(throws, { it.upRadii }, Side.LEFT)
        assertEquals(listOf(1.0, 2.0, 9.0, 10.0, 11.0), points.map { it.value })
        assertEquals(listOf(0, 0, 1, 2, 2), points.map { it.run })
    }

    @Test
    fun aLineBreaksAcrossADropButNotAtAGapOfThatLengthOnOneSideOnly() {
        val own = listOf(at(1.0), at(4.0), at(7.0))
        val points = offsetPoints(own, { it.upRadii }, Side.LEFT, listOf(Period(4.5, 6.8)))
        assertEquals(listOf(0, 0, 1), points.map { it.run })
    }

    @Test
    fun theTempoChartHasNoRulesWithoutATempoLine() {
        val chart = tempoChart(tempoOf(emptyList()), null)
        assertTrue(chart.rules.isEmpty())
        assertEquals(0.0, chart.yMin, 0.0)
        assertEquals(20.0, chart.yMax, 0.0)
    }
}
