package dev.jtrack.core.game

import dev.jtrack.core.util.jsToFixed
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The history screen's logic against the web app's own rendering (`shared/golden/history-view.json`). */
class HistoryViewTest {
    private val file = Json.parseToJsonElement(File("../../shared/golden/history-view.json").readText()) as JsonObject
    private val records = parseHistory((file["history"] as JsonPrimitive).content)
    private val views = file["views"] as JsonArray

    private fun str(v: Any?) = (v as JsonPrimitive).content

    private fun obj(v: Any?) = v as JsonObject

    private fun list(v: Any?) = v as JsonArray

    /** The records each golden view was rendered from. */
    private fun recordsOf(i: Int) =
        when (i) {
            4 -> records.take(4)
            5 -> records.take(2)
            else -> records
        }

    /** Presses the buttons the web view's player pressed. */
    private fun filterOf(
        all: List<RoundRecord>,
        clicks: JsonArray,
    ): HistoryFilter {
        var filter = HistoryFilter()
        for (c in clicks) {
            val group = choiceGroups(all, filter).first { it.title == str(obj(c)["group"]) }
            filter = group.choices.first { it.text == str(obj(c)["button"]) }.apply
        }
        return filter
    }

    @Test
    fun theGoldenRecordsAreRead() {
        assertEquals(40, records.size)
    }

    @Test
    fun filterRowsAndButtonsMatchTheWeb() {
        views.forEachIndexed { i, v ->
            val all = recordsOf(i)
            val filter = filterOf(all, list(obj(v)["click"]))
            val expected = list(obj(v)["choices"])
            val actual = choiceGroups(all, filter)
            assertEquals("view $i rows", expected.size, actual.size)
            expected.zip(actual).forEach { (e, a) ->
                assertEquals(str(obj(e)["title"]), a.title)
                val buttons = list(obj(e)["buttons"])
                assertEquals("view $i ${a.title}", buttons.size, a.choices.size)
                buttons.zip(a.choices).forEach { (be, c) ->
                    assertEquals(str(obj(be)["text"]), c.text)
                    val name = "${a.title} ${c.text}"
                    assertEquals("$name enabled", (obj(be)["enabled"] as JsonPrimitive).boolean, c.enabled)
                    assertEquals("$name pressed", (obj(be)["pressed"] as JsonPrimitive).boolean, c.pressed)
                }
            }
        }
    }

    @Test
    fun tilesChartsAndRowsMatchTheWeb() {
        views.forEachIndexed { i, v ->
            val all = recordsOf(i)
            val filter = filterOf(all, list(obj(v)["click"]))
            val shown = filterRounds(all, filter)
            val kpis = list(obj(v)["kpis"])
            val actualKpis = historyKpis(shown)
            assertEquals("view $i tiles", kpis.size, actualKpis.size)
            kpis.zip(actualKpis).forEach { (e, a) ->
                assertEquals(str(obj(e)["value"]), a.value)
                assertEquals(str(obj(e)["label"]), a.label)
                assertEquals(obj(e)["note"].let { if (it is JsonNull) null else str(it) }, a.note)
            }
            if (shown.isEmpty()) return@forEachIndexed
            val charts = list(obj(v)["charts"])
            val actualCharts = historyCharts(shown)
            assertEquals(charts.size, actualCharts.size)
            charts.zip(actualCharts).forEach { (e, a) ->
                val where = "view $i ${a.spec.title}"
                assertEquals(str(obj(e)["title"]), a.spec.title)
                assertEquals(where, (obj(e)["none"] as JsonPrimitive).boolean, a.scale == null)
                if (a.scale == null) return@forEach
                assertEquals(where, list(obj(e)["keys"]).map { str(it) }, a.keys)
                assertEquals(where, str(obj(e)["range"]), a.range)
                assertEquals(where, (obj(e)["hasZeroLine"] as JsonPrimitive).boolean, a.showsZeroLine)
                val polylines = runsOf(a).map { run -> run.joinToString(" ") { xy(it) } }
                assertEquals(where, list(obj(e)["lines"]).map { str(it) }, polylines)
                val dots = mutableListOf<List<String>>()
                a.lines.forEach { line ->
                    linePoints(line.values, a.scale).forEachIndexed { index, p ->
                        if (p != null) {
                            val color = if (line.second) "c2" else "c1"
                            dots += listOf(color, index.toString(), jsToFixed(p.first, 1), jsToFixed(p.second, 1))
                        }
                    }
                }
                assertEquals(where, list(obj(e)["dots"]).map { d -> list(d).map { str(it) } }, dots)
            }
            val rows = list(obj(v)["rows"])
            val newest = shown.takeLast(SHOWN_ROUNDS).reversed()
            assertEquals("view $i rows", rows.size, newest.size)
            rows.zip(newest).forEach { (e, r) -> assertEquals(list(e).map { str(it) }, historyRowCells(r)) }
            val more = str(obj(v)["more"])
            assertEquals(if (shown.size > SHOWN_ROUNDS) "Show all ${shown.size} rounds" else "", more)
            assertEquals(shown.any { it.analysis == null }, hasOlderRounds(shown))
        }
    }

    private fun xy(p: Pair<Double, Double>) = "${jsToFixed(p.first, 1)},${jsToFixed(p.second, 1)}"

    /** A chart's polylines as the web draws them: each run of rounds with values, if it has two or more. */
    private fun runsOf(chart: HistoryChart): List<List<Pair<Double, Double>>> {
        val out = mutableListOf<List<Pair<Double, Double>>>()
        for (line in chart.lines) {
            var run = mutableListOf<Pair<Double, Double>>()
            for (p in linePoints(line.values, chart.scale!!)) {
                if (p == null) {
                    if (run.size > 1) out += run
                    run = mutableListOf()
                } else {
                    run += p
                }
            }
            if (run.size > 1) out += run
        }
        return out
    }

    @Test
    fun aFlatLineGetsARangeAroundItsValue() {
        val line = ChartLine("x", false, listOf(5.0, 5.0, null))
        assertEquals(6.0, chartScale(listOf(line), false)!!.hi, 0.0)
        assertEquals(4.0, chartScale(listOf(line), false)!!.lo, 0.0)
        assertEquals(ChartScale(0.0, 5.0), chartScale(listOf(line), true))
        assertEquals(ChartScale(0.0, 1.0), chartScale(listOf(ChartLine("z", false, listOf(0.0))), true))
        assertNull(chartScale(listOf(ChartLine("x", false, listOf(null, null))), true))
    }

    @Test
    fun aSingleRoundIsCentered() {
        val p = linePoints(listOf(1.0), ChartScale(0.0, 2.0)).single()!!
        assertEquals(CHART_WIDTH_PX / 2, p.first, 1e-9)
        assertTrue(p.second > 0)
    }

    @Test
    fun theFilterDropsChoicesNoRoundHasAnyMore() {
        val kept = usableFilter(records.take(2), HistoryFilter(lengthSec = 120.0, balls = 3, pattern = "531"))
        assertEquals(HistoryFilter(lengthSec = null, balls = 3, pattern = null), kept)
    }

    @Test
    fun roundsAreKeptApartByApp() {
        val mixed = listOf(records[0], records[1].copy(app = APP_ANDROID), records[2].copy(app = APP_WEB))
        assertEquals(2, roundsOf(mixed, APP_WEB).size)
        assertEquals(1, roundsOf(mixed, APP_ANDROID).size)
    }
}
