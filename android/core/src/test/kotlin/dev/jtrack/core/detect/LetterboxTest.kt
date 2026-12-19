package dev.jtrack.core.detect

import org.junit.Assert.assertEquals
import org.junit.Test

class LetterboxTest {
    @Test
    fun fits1920x1080Into320() {
        val lb = computeLetterbox(1920, 1080, 320)
        assertEquals(Letterbox(320, 320.0 / 1920, 320.0 / 1920, 180.0 / 1080, 320, 180, 0, 70), lb)
    }

    @Test
    fun portraitFrameGetsHorizontalPadding() {
        val lb = computeLetterbox(1080, 1920, 416)
        assertEquals(416, lb.scaledHeightPx)
        assertEquals(234, lb.scaledWidthPx)
        assertEquals(91, lb.padXPx)
        assertEquals(0, lb.padYPx)
    }

    @Test
    fun roundsHalvesToEvenLikePython() {
        // 481 * 320/640 = 240.5: Python round gives 240 (JavaScript Math.round would give 241)
        val lb = computeLetterbox(640, 481, 320)
        assertEquals(240, lb.scaledHeightPx)
        assertEquals(40, lb.padYPx)
        assertEquals(listOf(0, 2, 2, 2, 3, 3), listOf(0.5, 1.5, 2.5, 2.4, 2.6, 3.0).map(::roundHalfEven))
    }

    @Test
    fun oddPaddingPutsTheExtraPixelAtTheBottom() {
        val lb = computeLetterbox(1000, 497, 320) // scaled 320 x 159, padding 161
        assertEquals(159, lb.scaledHeightPx)
        assertEquals(80, lb.padYPx)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsEmptySizes() {
        computeLetterbox(0, 1080, 320)
    }

    @Test
    fun roundTripsSourceInputSource() {
        val box = Box(100.5, 200.25, 140.0, 260.0)
        for ((w, h, s) in listOf(Triple(1920, 1080, 320), Triple(1280, 720, 416), Triple(1080, 1920, 416))) {
            val lb = computeLetterbox(w, h, s)
            val back = inputToSource(sourceToInput(box, lb), lb)
            assertEquals(box.x1, back.x1, 1e-9)
            assertEquals(box.y1, back.y1, 1e-9)
            assertEquals(box.x2, back.x2, 1e-9)
            assertEquals(box.y2, back.y2, 1e-9)
        }
    }

    @Test
    fun roundedImageEdgesMapExactlyToFrameEdges() {
        val lb = computeLetterbox(1366, 768, 416)
        val edges =
            Box(
                lb.padXPx.toDouble(),
                lb.padYPx.toDouble(),
                (lb.padXPx + lb.scaledWidthPx).toDouble(),
                (lb.padYPx + lb.scaledHeightPx).toDouble(),
            )
        val back = inputToSource(edges, lb)
        assertEquals(0.0, back.x1, 1e-9)
        assertEquals(0.0, back.y1, 1e-9)
        assertEquals(1366.0, back.x2, 1e-9)
        assertEquals(768.0, back.y2, 1e-9)
    }

    @Test
    fun mapsInputCornersToSourceCorners() {
        val lb = computeLetterbox(1920, 1080, 320)
        assertEquals(Box(0.0, 0.0, 1920.0, 1080.0), inputToSource(Box(0.0, 70.0, 320.0, 250.0), lb))
    }
}
