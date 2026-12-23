package dev.jtrack.core.game

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Translated from `src/game/settings.test.ts`. */
class SettingsTest {
    private fun eq(
        expected: Any?,
        actual: Any?,
    ) = org.junit.Assert.assertEquals(expected, actual)

    private fun <T : Any> nn(x: T?): T = x ?: error("expected a value")

    private val full =
        Settings(
            mirror = false,
            source = SourceKind.CAMERA,
            boxVisible = true,
            targetsVisible = true,
            box = SavedBox(100.0, 50.0, 900.0, 600.0, 1280.0, 720.0),
            target = Place(0.6, 0.1),
            radiusFrac = 0.12,
            trailStyle = TrailStyle.NEON,
            drillSec = 90,
            scoreMode = ScoreMode.HITS,
            hudVisible = true,
            ballCount = 5,
            pattern = "552",
            colorSearch = false,
            trailFadeSec = 45.0,
            autoCorrect = false,
            roundMode = RoundMode.SNIPER,
            bpm = 150.0,
            metronomePulse = false,
            metronomeRipple = false,
            metronomeTail = false,
            arcadePopups = false,
            visibleTrails = true,
            missSound = true,
        )

    /** The full settings' JSON with some keys replaced (a null value removes the key; use [JsonNull] to store null). */
    private fun saved(vararg over: Pair<String, JsonElement?>): String {
        val map = (Json.parseToJsonElement(serializeSettings(full)) as JsonObject).toMutableMap()
        for ((k, v) in over) if (v == null) map.remove(k) else map[k] = v
        return JsonObject(map).toString()
    }

    private fun num(x: Double) = JsonPrimitive(x)

    private fun str(x: String) = JsonPrimitive(x)

    private fun obj(vararg e: Pair<String, JsonElement>) = JsonObject(mapOf(*e))

    private val v2 = """{"version":2}"""

    private fun with(extra: String) = """{"version":2,$extra}"""

    @Test
    fun `round-trips`() {
        eq(full, parseSettings(serializeSettings(full)))
    }

    @Test
    fun `gives the defaults for nothing, bad JSON, an unknown version or a non-object`() {
        eq(defaultSettings, parseSettings(null))
        eq(defaultSettings, parseSettings("{oops"))
        eq(defaultSettings, parseSettings(saved("version" to num(3.0))))
        eq(defaultSettings, parseSettings(saved("version" to num(0.0))))
        eq(defaultSettings, parseSettings(saved("version" to str("2"))))
        eq(defaultSettings, parseSettings("[1,2]"))
        eq(defaultSettings, parseSettings("null"))
    }

    @Test
    fun `keeps the good fields when others are wrong`() {
        val got =
            parseSettings(
                saved(
                    "mirror" to str("yes"),
                    "box" to obj("x1" to num(1.0)),
                    "target" to obj("xFrac" to str("a"), "yFrac" to num(1.0)),
                ),
            )
        assertTrue(got.mirror)
        assertNull(got.box)
        assertNull(got.target)
        eq(SourceKind.CAMERA, got.source)
        eq(0.12, got.radiusFrac)
    }

    @Test
    fun `has the miss sound off unless it was saved on`() {
        assertFalse(parseSettings(v2).missSound)
        assertFalse(parseSettings(with(""""missSound":"yes"""")).missSound)
        assertTrue(parseSettings(with(""""missSound":true""")).missSound)
    }

    @Test
    fun `has visible arcs off unless they were saved on`() {
        assertFalse(parseSettings(v2).visibleTrails)
        assertFalse(parseSettings(with(""""visibleTrails":"yes"""")).visibleTrails)
        assertTrue(parseSettings(with(""""visibleTrails":true""")).visibleTrails)
    }

    @Test
    fun `has auto-correct on unless it was saved off`() {
        assertTrue(parseSettings(v2).autoCorrect)
        assertFalse(parseSettings(with(""""autoCorrect":false""")).autoCorrect)
    }

    @Test
    fun `has the metronome off at 120 BPM with its effects on and clamps the BPM`() {
        val got = parseSettings(v2)
        eq(RoundMode.BASIC, got.roundMode)
        eq(120.0, got.bpm)
        assertTrue(got.metronomePulse && got.metronomeRipple && got.metronomeTail)
        eq(MAX_BPM, parseSettings(with(""""bpm":9999""")).bpm)
        eq(120.0, parseSettings(with(""""bpm":"fast"""")).bpm)
    }

    @Test
    fun `reads the metronome switch of an older save as beat mode`() {
        fun mode(extra: String) = parseSettings(with(extra)).roundMode
        eq(RoundMode.BEAT, mode(""""metronomeOn":true"""))
        eq(RoundMode.BASIC, mode(""""metronomeOn":false"""))
        eq(RoundMode.SNIPER, mode(""""metronomeOn":true,"roundMode":"sniper""""))
        eq(RoundMode.BASIC, mode(""""roundMode":"zen""""))
    }

    @Test
    fun `rejects a box with a missing or non-positive frame or a non-finite number`() {
        val box = Json.parseToJsonElement(serializeSettings(full)).let { (it as JsonObject)["box"] as JsonObject }

        fun boxWith(
            k: String,
            v: JsonElement,
        ) = JsonObject(box + (k to v))
        for (
        bad in
        listOf(
            boxWith("frameWidthPx", num(0.0)),
            boxWith("frameHeightPx", num(-1.0)),
            boxWith("x2", JsonNull),
            boxWith("y1", str("top")),
        )
        ) {
            assertNull(parseSettings(saved("box" to bad)).box)
        }
    }

    @Test
    fun `drops a target that is not finite or absurdly far away`() {
        for ((x, y) in listOf(-1.0 to 0.0, 1e9 to 0.0, 0.5 to -1e9)) {
            assertNull(parseSettings(saved("target" to obj("xFrac" to num(x), "yFrac" to num(y)))).target)
        }
        nn(parseSettings(saved("target" to obj("xFrac" to num(0.5), "yFrac" to num(-0.2)))).target)
    }

    @Test
    fun `keeps a saved target when there is no box`() {
        eq(full.target, parseSettings(serializeSettings(full.copy(box = null))).target)
    }

    @Test
    fun `keeps the trail fade in range`() {
        eq(5.0, parseSettings(saved("trailFadeSec" to num(1.0))).trailFadeSec)
        eq(120.0, parseSettings(saved("trailFadeSec" to num(999.0))).trailFadeSec)
        eq(30.0, parseSettings(saved("trailFadeSec" to str("x"))).trailFadeSec)
    }

    @Test
    fun `keeps the radius in the slider range and an unknown source as none`() {
        eq(0.25, parseSettings(saved("radiusFrac" to num(5.0))).radiusFrac)
        eq(0.02, parseSettings(saved("radiusFrac" to num(0.0))).radiusFrac)
        eq(0.1, parseSettings(saved("radiusFrac" to str("x"))).radiusFrac)
        assertNull(parseSettings(saved("source" to str("tv"))).source)
    }

    @Test
    fun `reads a setup saved with difficulty presets`() {
        val radii = obj("easy" to num(0.2), "medium" to num(0.12), "hard" to num(0.05))
        eq(
            0.05,
            parseSettings(saved("radiusFrac" to null, "difficulty" to str("hard"), "presetRadii" to radii)).radiusFrac,
        )
        eq(
            0.1,
            parseSettings(saved("radiusFrac" to null, "difficulty" to str("custom"), "presetRadii" to radii))
                .radiusFrac,
        )
    }

    @Test
    fun `keeps a trail look 0-5 and takes anything else as the default`() {
        eq(TrailStyle.NEON, parseSettings(serializeSettings(full)).trailStyle)
        eq(TrailStyle.OFF, parseSettings(saved("trailStyle" to num(0.0))).trailStyle)
        eq(TrailStyle.BALL_COLOR, parseSettings(saved("trailStyle" to num(1.0))).trailStyle) // the web's Comet
        eq(TrailStyle.BALL_COLOR, parseSettings(saved("trailStyle" to num(5.0))).trailStyle) // its Psychedelic
        eq(TrailStyle.BALL_COLOR, parseSettings(saved("trailStyle" to num(9.0))).trailStyle)
        eq(TrailStyle.BALL_COLOR, parseSettings(saved("trailStyle" to str("3"))).trailStyle)
        eq(TrailStyle.BALL_COLOR, parseSettings(saved("trailStyle" to null)).trailStyle)
    }

    @Test
    fun `keeps a drill length on offer and defaults to 60 s otherwise`() {
        eq(90, parseSettings(serializeSettings(full)).drillSec)
        eq(60, parseSettings(saved("drillSec" to num(45.0))).drillSec)
        eq(0, parseSettings(saved("drillSec" to num(0.0))).drillSec)
        eq(60, parseSettings(saved("drillSec" to null)).drillSec)
    }

    @Test
    fun `takes an unknown or missing score mode as points`() {
        eq(ScoreMode.POINTS, parseSettings(saved("scoreMode" to str("x"))).scoreMode)
        eq(ScoreMode.POINTS, parseSettings(saved("scoreMode" to null)).scoreMode)
        eq(ScoreMode.HITS, parseSettings(serializeSettings(full)).scoreMode)
    }

    @Test
    fun `keeps the tracker HUD off unless a save says true`() {
        assertFalse(defaultSettings.hudVisible)
        assertFalse(parseSettings(saved("hudVisible" to str("yes"))).hudVisible)
        assertFalse(parseSettings(saved("hudVisible" to null)).hudVisible)
        assertTrue(parseSettings(serializeSettings(full)).hudVisible)
    }

    @Test
    fun `juggles 3 balls unless a save says 4 or 5`() {
        eq(3, defaultSettings.ballCount)
        eq(5, parseSettings(serializeSettings(full)).ballCount)
        eq(4, parseSettings(saved("ballCount" to num(4.0))).ballCount)
        for (bad in listOf(num(2.0), num(6.0), num(4.5), str("4"), JsonNull, str("five"), null)) {
            eq(3, parseSettings(saved("ballCount" to bad)).ballCount)
        }
    }

    @Test
    fun `keeps the color search off unless it was switched on`() {
        assertFalse(defaultSettings.colorSearch)
        assertFalse(parseSettings(saved("colorSearch" to str("yes"))).colorSearch)
        assertFalse(parseSettings(saved("colorSearch" to null)).colorSearch)
        assertTrue(parseSettings(serializeSettings(full.copy(colorSearch = true))).colorSearch)
        assertFalse(parseSettings(serializeSettings(full.copy(colorSearch = false))).colorSearch)
    }

    @Test
    fun `a version 1 save keeps the user choices but takes the new key defaults`() {
        val got =
            parseSettings(
                saved("version" to num(1.0), "colorSearch" to JsonPrimitive(true), "mirror" to JsonPrimitive(false)),
            )
        assertFalse(got.colorSearch)
        assertFalse(got.mirror)
        assertTrue(got.hudVisible)
        eq(SourceKind.CAMERA, got.source)
        assertTrue(parseSettings(serializeSettings(full.copy(colorSearch = true))).colorSearch)
    }

    @Test
    fun `parsing does not change the shared defaults`() {
        eq(0.1, parseSettings(null).radiusFrac)
        eq(0.1, defaultSettings.radiusFrac)
    }

    @Test
    fun `a saved radius above the web's maximum survives when the caller allows it`() {
        val text = serializeSettings(Settings(radiusFrac = 0.5).copy(radiusFrac = 0.5))
        assertEquals(MAX_RADIUS_FRAC, parseSettings(text).radiusFrac, 0.0)
        assertEquals(0.5, parseSettings(text, maxRadiusFrac = 0.8).radiusFrac, 0.0)
    }
}
