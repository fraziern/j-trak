package dev.jtrack.core.game

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/**
 * Translated from `src/game/roundDetail.test.ts`, plus the web's own export file (`shared/golden/history-export.json`,
 * made by `tools/exportHistoryGolden.ts`): it imports, and writes back as the same JSON.
 */
class RoundDetailTest {
    private val golden = File("../../shared/golden/history-export.json").readText()

    private fun detailOf(): RoundDetail = parseExport(golden)[0].detail ?: error("no detail")

    private fun mutated(change: (JsonObject) -> Map<String, JsonElement>): JsonObject {
        val detail = detailJson(detailOf())
        return JsonObject(detail + change(detail))
    }

    private fun num(n: Int) = JsonPrimitive(n)

    private fun obj(vararg pairs: Pair<String, JsonElement>) = JsonObject(mapOf(*pairs))

    @Test
    fun theWebExportImportsWithEverythingItHolds() {
        val rounds = parseExport(golden)
        assertEquals(3, rounds.size)
        val first = rounds[0]
        assertEquals(4, first.record.balls)
        assertEquals("552", first.record.pattern)
        assertEquals(120, first.record.metronome?.bpm)
        assertNull(first.record.analysis?.widthSdRadii)
        assertEquals(1.25, first.record.analysis?.spreadOwnRadii)
        val d = first.detail ?: error("no detail")
        assertEquals(1, d.throws.size)
        assertEquals(Side.LEFT, d.throws[0].side)
        assertEquals(ScoreMode.POINTS, d.mode)
        assertEquals(20.0, d.targets?.left?.radiusPx)
        assertEquals(ArcDirection.LTR, d.arcs[0].direction)
        assertEquals("data:image/jpeg;base64,AAAA", d.stillUrl)
        assertEquals(120.0, d.metronomeBpm)
        assertNull(rounds[1].detail)
        assertEquals(APP_ANDROID, rounds[2].record.app)
        assertNull(first.record.app)
    }

    @Test
    fun theExportWritesBackAsTheSameJson() {
        val back = serializeExport(parseExport(golden))
        assertEquals(Json.parseToJsonElement(golden), Json.parseToJsonElement(back))
    }

    @Test
    fun aRoundTripKeepsRoundsWithAndWithoutDetail() {
        val rounds = parseExport(golden)
        assertEquals(rounds, parseExport(serializeExport(rounds)))
    }

    @Test
    fun rejectsWhatTheDashboardCouldNotDraw() {
        fun bad(
            key: String,
            value: JsonElement,
        ) = assertNull(parseDetail(mutated { mapOf(key to value) }))
        assertNull(parseDetail(null))
        assertNull(parseDetail(JsonPrimitive("x")))
        bad("throws", JsonPrimitive("many"))
        bad("mode", JsonPrimitive("both"))
        bad("throws", JsonArray(listOf(obj("tSec" to num(1)))))
        bad("arcs", JsonArray(listOf(obj("points" to JsonArray(emptyList())))))
        bad("targets", obj())
        bad("stillUrl", JsonPrimitive("javascript:alert(1)"))
        bad("frame", obj("widthPx" to num(0), "heightPx" to num(480)))
        bad("metronomeBpm", JsonNull)
    }

    @Test
    fun rejectsASummaryTheDashboardWouldChokeOn() {
        val noMean = mutated { d -> mapOf("summary" to JsonObject((d["summary"] as JsonObject) - "meanScore")) }
        assertNull(parseDetail(noMean))
        val thinSide =
            mutated { d ->
                val summary = d["summary"] as JsonObject
                mapOf("summary" to JsonObject(summary + ("left" to obj("scored" to num(1)))))
            }
        assertNull(parseDetail(thinSide))
    }

    @Test
    fun acceptsNoTargetsAndNoStill() {
        assertNotNull(parseDetail(mutated { mapOf("targets" to JsonNull, "stillUrl" to JsonNull) }))
    }

    @Test
    fun badTextOrAnotherVersionGivesNothingAndABadRoundIsSkipped() {
        assertEquals(emptyList<StoredRound>(), parseExport("nope"))
        assertEquals(emptyList<StoredRound>(), parseExport("""{"version":2,"rounds":[]}"""))
        assertEquals(emptyList<StoredRound>(), parseExport("""{"version":1,"rounds":3}"""))
        val text = """{"version":1,"rounds":[{"record":{"hits":9}},{"record":${Json.parseToJsonElement(
            golden,
        ).let { (((it as JsonObject)["rounds"] as JsonArray)[1] as JsonObject)["record"] }},"detail":{"throws":1}}]}"""
        val rounds = parseExport(text)
        assertEquals(1, rounds.size)
        assertNull(rounds[0].detail)
    }
}
