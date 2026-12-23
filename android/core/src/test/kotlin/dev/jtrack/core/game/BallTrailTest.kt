package dev.jtrack.core.game

import dev.jtrack.core.detect.ColorSample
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
    fun onlyThePsychedelicLookReachesTheBall() {
        val ribbon = ballTrail(track(), 720.0, TrailStyle.BALL_COLOR).single() as FadingRibbon
        assertEquals(290.0 - 31.0, ribbon.head.xPx, 1e-6)
        val beads = ballTrail(track(), 720.0, TrailStyle.BEADS).map { it as TrailDot }
        assertTrue(beads.all { it.center.xPx <= 290.0 - 31.0 + 1e-6 })
        val wild = ballTrail(track(), 720.0, TrailStyle.PSYCHEDELIC).filterIsInstance<ColoredRibbon>()
        assertEquals(3, wild.size)
        assertTrue(wild.any { r -> r.ribbon.left.any { it.xPx > 280.0 } })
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

    /** One fill as the web makes it: a colored ribbon is one fill per piece there. */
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
            is TrailDot -> listOf(Fill(emptyList(), m, m.color, null, m.additive))
            is ColoredRibbon ->
                m.colors.mapIndexed { i, c ->
                    val (l, r) = m.ribbon.left to m.ribbon.right
                    Fill(listOf(l[i], l[i + 1], r[i + 1], r[i]), null, c, null, m.additive)
                }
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
        val file = Json.parseToJsonElement(File("../golden/trails.json").readText()) as JsonObject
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
                val actual = ballTrail(ball, 720.0, style, num(case["pulse"])).flatMap { fills(it) }
                assertEquals("$where fills", expected.size, actual.size)
                expected.zip(actual).forEachIndexed { i, (e, a) -> assertFill("$where #$i", e as JsonObject, a) }
                compared += actual.size
            }
        }
        assertTrue("compared only $compared", compared > 500)
    }
}
