package dev.jtrack.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.jtrack.app.ui.drawTrails
import dev.jtrack.core.detect.ColorSample
import dev.jtrack.core.game.TrailStyle
import dev.jtrack.core.game.ballTrail
import dev.jtrack.core.track.Track
import dev.jtrack.core.track.TrackStatus
import dev.jtrack.core.track.TrailPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The trail looks drawn on a device. Their shapes are compared with the web's in core's `BallTrailTest`. */
@RunWith(AndroidJUnit4::class)
class TrailDrawTest {
    /** A blue ball moving right along y = 100, now at x = 350. */
    private val ball =
        Track(
            1,
            TrackStatus.ACTIVE,
            0,
            350.0,
            100.0,
            600.0,
            0.0,
            ColorSample(240.0, 1.0, 1.0, 9),
            9,
            9,
            0,
            0.0,
            0.0,
            List(30) { TrailPoint(it / 60.0, 60.0 + it * 10.0, 100.0) },
            50.0,
        )

    private fun drawn(style: TrailStyle): PixelMap {
        val image = ImageBitmap(400, 200)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(400f, 200f)) {
            drawRect(Color(0xFF202020))
            drawTrails(ballTrail(ball, 720.0, style), 1f) { Offset(it.xPx.toFloat(), it.yPx.toFloat()) }
        }
        return image.toPixelMap()
    }

    private fun PixelMap.changed(xs: IntRange): List<Color> =
        xs.flatMap { x -> (0 until height).map { this[x, it] } }.filter { it != Color(0xFF202020) }

    @Test
    fun everyLookDrawsAndOnlyTheWildOneCoversTheBall() {
        assertEquals(0, drawn(TrailStyle.OFF).changed(0..399).size)
        for (style in TrailStyle.entries - TrailStyle.OFF) {
            val pixels = drawn(style)
            assertTrue("$style draws too little", pixels.changed(0..399).size > 200)
            val onTheBall = pixels.changed(345..355).isNotEmpty()
            assertEquals("$style on the ball", style == TrailStyle.PSYCHEDELIC, onTheBall)
        }
    }

    @Test
    fun theLooksHaveTheirColors() {
        for (style in listOf(TrailStyle.BALL_COLOR, TrailStyle.BEADS, TrailStyle.NEON)) {
            assertTrue("$style is not blue", drawn(style).changed(250..320).count { it.blue > it.red + 0.2f } > 50)
        }
        assertTrue("the comet is not white", drawn(TrailStyle.COMET).changed(250..320).all { it.blue - it.red < 0.05f })
        val wild = drawn(TrailStyle.PSYCHEDELIC).changed(200..350)
        assertTrue("no red", wild.any { it.red > it.blue + 0.2f })
        assertTrue("no blue", wild.any { it.blue > it.red + 0.2f })
    }
}
