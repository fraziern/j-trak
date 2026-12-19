package dev.jtrack.core.game

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Translated from `src/game/history.test.ts`. */
class HistoryTest {
    private fun eq(
        expected: Any?,
        actual: Any?,
    ) = org.junit.Assert.assertEquals(expected, actual)

    private fun <T : Any> nn(x: T?): T = x ?: error("expected a value")

    private fun round(
        points: Int = 100,
        hits: Int = 8,
        throws: Int = 10,
    ) = RoundRecord(
        endedAtMs = 1_700_000_000_000,
        durationSec = 60.0,
        plannedSec = 60.0,
        points = points,
        hits = hits,
        throws = throws,
        bestStreak = 4,
    )

    private fun roundObject(
        points: Int = 100,
        extra: Map<String, Any?> = emptyMap(),
    ): JsonObject {
        val base = Json.parseToJsonElement(serializeHistory(listOf(round(points = points)))) as JsonObject
        val rec = (base["records"] as JsonArray)[0] as JsonObject
        val map = rec.toMutableMap()
        for ((k, v) in extra) {
            map[k] =
                when (v) {
                    null -> kotlinx.serialization.json.JsonNull
                    is Number -> JsonPrimitive(v)
                    is String -> JsonPrimitive(v)
                    is JsonObject -> v
                    else -> error("bad")
                }
        }
        return JsonObject(map)
    }

    private fun text(
        records: List<kotlinx.serialization.json.JsonElement>,
        version: Int = HISTORY_VERSION,
    ) = buildJsonObject {
        put("version", version)
        put("records", JsonArray(records))
    }.toString()

    private val analysis =
        RoundAnalysis(
            spreadTargetRadii = 0.8,
            spreadOwnRadii = 0.5,
            heightSdRadii = 0.4,
            widthSdRadii = 0.3,
            drops = 2,
            dropsPerMin = 1.5,
            longestRun = 30,
            meanRun = 20.0,
            bpm = 150.0,
            bpmSdPct = 12.0,
            activeFrac = 0.9,
            accuracyChange = null,
            spreadChange = -0.1,
        )

    @Test
    fun `round-trips the records in order`() {
        val list = listOf(round(points = 1), round(points = 2))
        eq(list, parseHistory(serializeHistory(list)))
    }

    @Test
    fun `gives an empty history for missing, unreadable or another-version text`() {
        eq(emptyList<Any>(), parseHistory(null))
        eq(emptyList<Any>(), parseHistory("not json"))
        eq(emptyList<Any>(), parseHistory("[]"))
        eq(emptyList<Any>(), parseHistory(text(listOf(roundObject()), HISTORY_VERSION + 1)))
        eq(emptyList<Any>(), parseHistory("""{"version":$HISTORY_VERSION,"records":5}"""))
    }

    @Test
    fun `still loads a record saved with a difficulty`() {
        val got = parseHistory(text(listOf(roundObject(7, mapOf("difficulty" to "hard")))))
        eq(listOf(7), got.map { it.points })
    }

    @Test
    fun `skips bad records and keeps the good ones`() {
        val records =
            listOf(
                roundObject(1),
                roundObject(extra = mapOf("points" to "lots")),
                roundObject(extra = mapOf("hits" to 11)),
                roundObject(extra = mapOf("throws" to -1)),
                kotlinx.serialization.json.JsonNull,
                roundObject(2),
            )
        eq(listOf(1, 2), parseHistory(text(records)).map { it.points })
    }

    @Test
    fun `round-trips a round's analysis with null where it could not be worked out`() {
        val back = parseHistory(serializeHistory(listOf(round().copy(analysis = analysis))))
        eq(analysis, back[0].analysis)
    }

    @Test
    fun `round-trips the ball count and ignores a bad one`() {
        eq(4, parseHistory(serializeHistory(listOf(round().copy(balls = 4))))[0].balls)
        val bad =
            text(
                listOf(
                    roundObject(extra = mapOf("balls" to "four")),
                    roundObject(extra = mapOf("balls" to 2.5)),
                ),
            )
        eq(listOf(null, null), parseHistory(bad).map { it.balls })
    }

    @Test
    fun `skips a record with a fractional count`() {
        val got = parseHistory(text(listOf(roundObject(extra = mapOf("hits" to 2.5)), roundObject(2))))
        assertEquals(listOf(2), got.map { it.points })
    }

    @Test
    fun `drops an analysis with a negative count`() {
        val back = parseHistory(serializeHistory(listOf(round().copy(analysis = analysis.copy(drops = -1)))))
        eq(1, back.size)
        assertNull(back[0].analysis)
    }

    @Test
    fun `drops a malformed analysis but keeps the round`() {
        val bad =
            buildJsonObject {
                put("drops", "many")
                put("longestRun", 4)
            }
        val back = parseHistory(text(listOf(roundObject(3, mapOf("analysis" to bad)))))
        eq(listOf(3), back.map { it.points })
        assertNull(back[0].analysis)
    }

    @Test
    fun `keeps only the newest records`() {
        val many = List(MAX_RECORDS + 5) { round(points = it) }
        val back = parseHistory(serializeHistory(many))
        eq(MAX_RECORDS, back.size)
        eq(5, back[0].points)
    }

    @Test
    fun `addRecord appends without changing the input and drops the oldest past the limit`() {
        val list = List(MAX_RECORDS) { round(points = it) }
        val next = addRecord(list, round(points = 999))
        eq(MAX_RECORDS, list.size)
        eq(MAX_RECORDS, next.size)
        eq(1, next[0].points)
        eq(999, next.last().points)
    }

    @Test
    fun `accuracyOf is hits over throws or null with no throws`() {
        eq(0.75, accuracyOf(round(hits = 3, throws = 4)))
        assertNull(accuracyOf(round(hits = 0, throws = 0)))
    }

    @Test
    fun `summarizeHistory is null for no rounds`() {
        assertNull(summarizeHistory(emptyList()))
    }

    @Test
    fun `summarizeHistory gives the best and means and no trend until there are enough rounds`() {
        val s = nn(summarizeHistory(listOf(round(points = 50), round(points = 150, hits = 5))))
        eq(2, s.rounds)
        eq(150, s.bestPoints)
        eq(100.0, s.meanPoints)
        assertNull(s.pointsTrend)
        assertTrue(kotlin.math.abs(s.meanAccuracy!! - 0.65) < 1e-9)
    }

    @Test
    fun `summarizeHistory compares the newest rounds with the ones before them`() {
        val before = List(TREND_WINDOW) { round(points = 100) }
        val recent = List(TREND_WINDOW) { round(points = 130) }
        val s = nn(summarizeHistory(before + recent))
        eq(130.0, s.recentPoints)
        eq(30.0, s.pointsTrend)
    }

    @Test
    fun `summarizeHistory ignores rounds without throws in the accuracy mean`() {
        val s = nn(summarizeHistory(listOf(round(points = 0, hits = 0, throws = 0), round())))
        assertTrue(kotlin.math.abs(s.meanAccuracy!! - 0.8) < 1e-9)
    }

    @Test
    fun `keeps the metronome fields and parses old records without them`() {
        val base = round()
        val withM = base.copy(metronome = MetronomeRecord(120, 3, 1, 0))
        val parsed = parseHistory(serializeHistory(listOf(base, withM)))
        assertNull(parsed[0].metronome)
        eq(MetronomeRecord(120, 3, 1, 0), parsed[1].metronome)
    }

    @Test
    fun `pattern names are trimmed, joined, limited and otherwise none`() {
        eq("552", parsePattern("  552 "))
        eq("Mills Mess", parsePattern("Mills   Mess"))
        eq(24, parsePattern("x".repeat(40)).length)
        eq("", parsePattern(552))
        eq("", parsePattern(null))
    }

    @Test
    fun `a saved round keeps its pattern only when not empty`() {
        fun read(pattern: Any) = parseHistory(text(listOf(roundObject(extra = mapOf("pattern" to pattern)))))[0]
        eq("552", read("552").pattern)
        assertNull(read("  ").pattern)
        assertNull(read(7).pattern)
    }

    @Test
    fun `patternsOf lists each pattern once with numbers in numeric order`() {
        val list = listOf("744", "51", "744").map { round().copy(pattern = it) }
        eq(listOf("51", "744"), patternsOf(list + round()))
    }

    @Test
    fun `editRound changes only the ball count and pattern`() {
        val before = round().copy(balls = 3)
        val after = editRound(before, RoundEdit(4, " 552 "))
        eq(before.copy(balls = 4, pattern = "552"), after)
        eq(3, before.balls)
    }

    @Test
    fun `editRound removes what is left empty`() {
        val after = editRound(round().copy(balls = 4, pattern = "552"), RoundEdit(null, " "))
        eq(round(), after)
    }
}
