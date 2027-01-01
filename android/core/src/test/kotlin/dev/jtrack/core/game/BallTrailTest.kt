package dev.jtrack.core.game

import dev.jtrack.core.detect.ColorSample
import dev.jtrack.core.detect.ballColorNames
import dev.jtrack.core.track.Track
import dev.jtrack.core.track.TrackStatus
import dev.jtrack.core.track.TrailPoint
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BallTrailTest {
    /** A ball moving right at 600 px/s for 30 frames at 60 fps, now at x = 290. */
    private fun track(
        status: TrackStatus = TrackStatus.ACTIVE,
        coastSec: Double = 0.0,
        gapAt: Int = -1,
        sizePx: Double = 50.0,
    ): Track {
        val trail = List(30) { TrailPoint(it / 60.0, it * 10.0, 100.0, it == gapAt) }
        return Track(1, status, 0, 290.0, 100.0, 600.0, 0.0, null, 9, 9, 0, coastSec, 0.0, trail, sizePx)
    }

    private val looks = TrailStyle.entries - TrailStyle.OFF

    @Test
    fun theLooksEndBehindTheBall() {
        val ribbon = ballTrail(track(), 720.0, TrailStyle.BALL_COLOR).single() as FadingRibbon
        assertEquals(290.0 - 31.0, ribbon.head.xPx, 1e-6)
        val beads = ballTrail(track(), 720.0, TrailStyle.BEADS).map { it as TrailDot }
        assertTrue(beads.all { it.center.xPx <= 290.0 - 31.0 + 1e-6 })
    }

    @Test
    fun onlyABallInFlightHasOne() {
        for (style in looks) {
            assertTrue(ballTrail(track(TrackStatus.DORMANT), 720.0, style).isEmpty())
            assertTrue(ballTrail(track(TrackStatus.TENTATIVE), 720.0, style).isEmpty())
            assertTrue(ballTrail(track(coastSec = 0.2), 720.0, style).isEmpty())
        }
        assertTrue(ballTrail(track(), 720.0, TrailStyle.OFF).isEmpty())
    }

    private fun hueOf(
        name: String?,
        learnedHueDeg: Double?,
    ): Hsl =
        trailColor(
            track().copy(
                color = learnedHueDeg?.let { ColorSample(it, 0.5, 0.5, 50) },
                colorClassId = name?.let { ballColorNames.indexOf(it) },
            ),
        )

    @Test
    fun aHueFromTheHandsOrTheWallIsNotTheBalls() {
        for (skinOrWall in listOf(5.0, 28.0, 342.0, 217.0)) assertEquals(275.0, hueOf("purple", skinOrWall).hueDeg, 0.0)
        assertEquals(357.0, hueOf("red", 40.0).hueDeg, 0.0)
        assertEquals(1.0, hueOf("white", 20.0).lightness, 0.0)
        assertEquals("no pixels with color", 275.0, hueOf("purple", null).hueDeg, 0.0)
    }

    @Test
    fun aHueThatFitsTheNameIsKept() {
        assertEquals(4.0, hueOf("red", 4.0).hueDeg, 0.0)
        assertEquals(290.0, hueOf("purple", 290.0).hueDeg, 0.0)
        // The detector mixes these two names up; the trail must not change with them.
        assertEquals(hueOf("blue", 215.0), hueOf("lightblue", 215.0))
    }

    @Test
    fun aBallWithoutANamedColorKeepsItsLearnedHue() {
        for (name in listOf("unknown", null)) {
            assertEquals(40.0, hueOf(name, 40.0).hueDeg, 0.0)
            assertEquals(1.0, hueOf(name, null).lightness, 0.0)
        }
    }

    // ---- against the web's own drawing (`tools/exportTrailGolden.ts`)

    private fun num(e: JsonElement?) = (e as JsonPrimitive).double

    private fun nums(e: JsonElement?) = (e as JsonArray).map { num(it) }

    private fun assertPoints(
        where: String,
        expected: List<Double>,
        actual: List<Pt>,
    ) {
        assertEquals("$where points", expected.size, actual.size * 2)
        actual.forEachIndexed { i, p ->
            assertEquals("$where x$i", expected[2 * i], p.xPx, 1e-5)
            assertEquals("$where y$i", expected[2 * i + 1], p.yPx, 1e-5)
        }
    }

    /** The web's `hsl(275 100% 78.4% / 0.300)`: the hue is rounded to a degree, the opacity to 0.001. */
    private fun assertColor(
        where: String,
        css: JsonElement?,
        actual: Hsl,
    ) {
        val hsla = Regex("[0-9.]+").findAll((css as JsonPrimitive).content).map { it.value.toDouble() }.toList()
        assertEquals("$where hue", hsla[0], actual.hueDeg, 0.51)
        assertEquals("$where saturation", hsla[1], actual.saturation * 100, 1e-6)
        assertEquals("$where lightness", hsla[2], actual.lightness * 100, 1e-6)
        assertEquals("$where alpha", hsla[3], actual.alpha, 5.1e-4)
    }

    /** One fill as the web makes it. */
    private class Fill(
        val points: List<Pt>,
        val dot: TrailDot?,
        val color: Hsl,
        val fades: FadingRibbon?,
        val additive: Boolean,
    )

    private fun fills(m: TrailMark): List<Fill> =
        when (m) {
            is FadingRibbon -> {
                // The web moves to the first point and then draws to it too.
                val outline = m.ribbon.left.take(1) + m.ribbon.left + m.ribbon.right.asReversed()
                listOf(Fill(outline, null, m.color, m, m.additive))
            }
            is TrailDot -> listOf(Fill(emptyList(), m, m.color, null, false))
        }

    private fun assertFill(
        where: String,
        e: JsonObject,
        a: Fill,
    ) {
        assertEquals("$where additive", (e["additive"] as JsonPrimitive).boolean, a.additive)
        if (a.dot != null) {
            val (x, y, r) = nums(e["circle"])
            assertPoints(where, listOf(x, y), listOf(a.dot.center))
            assertEquals("$where radius", r, a.dot.radiusPx, 1e-5)
        } else {
            assertPoints(where, nums(e["points"]), a.points)
        }
        if (a.fades == null) return assertColor(where, e["fill"], a.color)
        val gradient = e["fill"] as JsonObject
        assertPoints("$where from", nums(gradient["from"]), listOf(a.fades.tail))
        assertPoints("$where to", nums(gradient["to"]), listOf(a.fades.head))
        val stops = gradient["stops"] as JsonArray
        assertColor("$where tail", stops[0], a.color.copy(alpha = 0.0))
        assertColor("$where head", stops[1], a.color)
    }

    @Test
    fun everyLookIsTheWebs() {
        val file = Json.parseToJsonElement(File("../../shared/golden/trails.json").readText()) as JsonObject
        var compared = 0
        for (case in (file["cases"] as JsonArray).map { it as JsonObject }) {
            val trail =
                (case["trail"] as JsonArray).map { it as JsonObject }.map {
                    TrailPoint(num(it["tSec"]), num(it["xPx"]), num(it["yPx"]), it["gap"] != null)
                }
            val color = case["hueDeg"].takeIf { it != JsonNull }?.let { ColorSample(num(it), 1.0, 1.0, 9) }
            val ball =
                track().copy(color = color, trail = trail, sizePx = num(case["sizePx"]))
            for (look in (case["looks"] as JsonArray).map { it as JsonObject }) {
                val style = checkNotNull(TrailStyle.fromValue(num(look["style"])))
                val where = "${case["name"]} $style"
                val expected = look["shapes"] as JsonArray
                val actual = ballTrail(ball, 720.0, style).flatMap { fills(it) }
                assertEquals("$where fills", expected.size, actual.size)
                expected.zip(actual).forEachIndexed { i, (e, a) -> assertFill("$where #$i", e as JsonObject, a) }
                compared += actual.size
            }
        }
        assertTrue("compared only $compared", compared > 50)
    }
}
