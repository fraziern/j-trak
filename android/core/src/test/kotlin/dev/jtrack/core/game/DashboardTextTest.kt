package dev.jtrack.core.game

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * The dashboard's numbers against the web app's own: `shared/golden/dashboard-metrics.json` was made by the web's
 * `renderMetrics` (`tools/exportDashboardGolden.ts`) for three rounds; every block, line and cell must match.
 */
class DashboardTextTest {
    private val file =
        Json.parseToJsonElement(File("../../shared/golden/dashboard-metrics.json").readText()) as JsonObject
    private val cases = file["cases"] as JsonArray

    private fun str(v: Any?) = (v as JsonPrimitive).content

    private fun inputOf(o: JsonObject): MetricsInput {
        val throws = (o["throws"] as JsonArray).map { parseThrow(it) ?: error("bad throw") }
        val earlier = (o["earlier"] as JsonArray).map { parseRound(it) ?: error("bad record") }
        return MetricsInput(
            throws = throws,
            endSec = (o["endSec"] as JsonPrimitive).double,
            durationSec = (o["durationSec"] as JsonPrimitive).double,
            plannedSec = (o["plannedSec"] as JsonPrimitive).double,
            summary = parseSummary(o["summary"]) ?: error("bad summary"),
            mode = ScoreMode.fromCode(str(o["mode"])) ?: error("bad mode"),
            mirrored = (o["mirrored"] as JsonPrimitive).boolean,
            earlier = earlier,
            metronomeBpm = (o["metronomeBpm"] as? JsonPrimitive)?.double,
        )
    }

    /** As the web has it, but for the stops, which the app counts by its own rule. */
    private fun expectedPart(
        p: JsonObject,
        stops: String,
    ): BlockPart =
        when (str(p["kind"])) {
            "stats" ->
                BlockPart.Stats(
                    (p["items"] as JsonArray).map { str(it) }.map { if (it.endsWith(" drops")) stops else it },
                )
            "line" -> BlockPart.Line(str(p["text"]), (p["note"] as JsonPrimitive).boolean)
            else ->
                BlockPart.Table(
                    (p["head"] as JsonArray).map { str(it) },
                    (p["rows"] as JsonArray).map { row -> (row as JsonArray).map { str(it) } },
                )
        }

    @Test
    fun everyBlockMatchesTheWebApp() {
        assertEquals(3, cases.size)
        for (case in cases) {
            val c = case as JsonObject
            val name = str(c["name"])
            val input = inputOf(c["input"] as JsonObject)
            val stops = stopsText(roundStops(input.throws, input.endSec).count)
            val expected =
                (c["blocks"] as JsonArray).map { b ->
                    val o = b as JsonObject
                    val parts = (o["parts"] as JsonArray).map { expectedPart(it as JsonObject, stops) }
                    MetricsBlock(str(o["title"]), parts)
                }
            val actual = metricsBlocks(input)
            assertEquals(name, expected.map { it.title }, actual.map { it.title })
            for ((e, a) in expected.zip(actual)) assertEquals("$name / ${e.title}", e, a)
        }
    }

    @Test
    fun theNullTextOfAMissingBpmIsAbsentNotZero() {
        val c = (cases[0] as JsonObject)["input"] as JsonObject
        assertEquals(null, (c["metronomeBpm"] as? JsonPrimitive)?.contentOrNull)
        assertEquals(4, metricsBlocks(inputOf(c)).size)
    }
}
