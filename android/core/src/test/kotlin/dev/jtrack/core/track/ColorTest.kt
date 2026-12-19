package dev.jtrack.core.track

import dev.jtrack.core.detect.Box
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

/** A size x size RGBA image: gray background with a colored disc (white core) at the center. */
private fun ball(
    rgb: IntArray,
    size: Int = 40,
    background: Int = 40,
): ByteArray {
    val data = ByteArray(size * size * 4)
    val c = size / 2.0
    for (y in 0 until size) {
        for (x in 0 until size) {
            val d = hypot(x - c, y - c)
            val i = (y * size + x) * 4
            val px =
                when {
                    d < 3 -> intArrayOf(255, 255, 255)
                    d < 10 -> rgb
                    else -> intArrayOf(background, background, background)
                }
            data[i] = px[0].toByte()
            data[i + 1] = px[1].toByte()
            data[i + 2] = px[2].toByte()
            data[i + 3] = 255.toByte()
        }
    }
    return data
}

private val box = Box(5.0, 5.0, 35.0, 35.0)

class ColorTest {
    @Test
    fun rgbToHsvMapsPrimariesAndGrays() {
        assertEquals(Hsv(0.0, 1.0, 1.0), rgbToHsv(255, 0, 0))
        assertEquals(120.0, rgbToHsv(0, 255, 0).hueDeg, 0.0)
        assertEquals(240.0, rgbToHsv(0, 0, 255).hueDeg, 0.0)
        assertEquals(Hsv(0.0, 0.0, 128 / 255.0), rgbToHsv(128, 128, 128))
        assertEquals(Hsv(0.0, 0.0, 0.0), rgbToHsv(0, 0, 0))
        assertTrue(rgbToHsv(255, 0, 1).hueDeg > 350) // slightly below red wraps to ~360
    }

    @Test
    fun readsRedGreenAndBlueBalls() {
        for ((rgb, hue) in listOf(
            intArrayOf(255, 40, 40) to 0.0,
            intArrayOf(40, 255, 60) to 125.0,
            intArrayOf(50, 90, 255) to 225.0,
        )) {
            val s = sampleBoxColor(ball(rgb), 40, 40, box)
            assertNotNull(s)
            assertTrue(hueDistanceDeg(s?.hueDeg ?: -999.0, hue) < 10)
            assertTrue((s?.saturation ?: 0.0) > 0.6)
        }
    }

    @Test
    fun ignoresTheWhiteCoreAndGrayBackground() {
        val s = sampleBoxColor(ball(intArrayOf(255, 40, 40)), 40, 40, Box(0.0, 0.0, 40.0, 40.0))
        assertTrue(hueDistanceDeg(s?.hueDeg ?: -999.0, 0.0) < 5)
    }

    @Test
    fun returnsNullForWhiteDimOrEmpty() {
        assertNull(sampleBoxColor(ball(intArrayOf(255, 255, 255)), 40, 40, box))
        assertNull(sampleBoxColor(ball(intArrayOf(60, 10, 10)), 40, 40, box))
        assertNull(sampleBoxColor(ball(intArrayOf(255, 40, 40)), 40, 40, Box(0.0, 0.0, 4.0, 4.0)))
    }

    @Test
    fun clipsABoxThatHangsOverTheEdge() {
        assertNotNull(sampleBoxColor(ball(intArrayOf(40, 255, 60)), 40, 40, Box(-10.0, -10.0, 60.0, 60.0)))
    }

    @Test
    fun hueDistanceWraps() {
        assertEquals(20.0, hueDistanceDeg(350.0, 10.0), 1e-12)
        assertEquals(180.0, hueDistanceDeg(0.0, 180.0), 1e-12)
    }
}
