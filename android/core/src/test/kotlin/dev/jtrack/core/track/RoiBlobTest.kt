package dev.jtrack.core.track

import dev.jtrack.core.util.jsHypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Port of `src/track/roiBlob.test.ts`. */
class RoiBlobTest {
    /** One glow: where, and its color. */
    private class Ball(
        val x: Double,
        val y: Double,
        val r: Int,
        val g: Int,
        val b: Int,
    )

    private fun ball(
        x: Double,
        y: Double,
        r: Int,
        g: Int,
        b: Int,
    ) = Ball(x, y, r, g, b)

    private fun ByteArray.setPixel(
        i: Int,
        r: Int,
        g: Int,
        b: Int,
    ) {
        this[i] = r.toByte()
        this[i + 1] = g.toByte()
        this[i + 2] = b.toByte()
        this[i + 3] = 255.toByte()
    }

    /** A dark image with round glows, a white core in the middle. */
    private fun scene(
        widthPx: Int,
        heightPx: Int,
        balls: List<Ball>,
        originXPx: Int = 0,
        originYPx: Int = 0,
    ): RoiImage {
        val rgba = ByteArray(widthPx * heightPx * 4)
        for (i in 0 until widthPx * heightPx) rgba.setPixel(i * 4, 20, 20, 20) // dark gray background
        for (b in balls) {
            for (y in 0 until heightPx) {
                for (x in 0 until widthPx) {
                    val d = jsHypot(x - (b.x - originXPx), y - (b.y - originYPx))
                    val i = (y * widthPx + x) * 4
                    if (d <= 3) {
                        rgba.setPixel(i, 255, 255, 255) // white-hot core
                    } else if (d <= 9) {
                        rgba.setPixel(i, b.r, b.g, b.b) // colored glow
                    }
                }
            }
        }
        return RoiImage(rgba, widthPx, heightPx, originXPx, originYPx)
    }

    private val green = 120.0
    private val orange = 16.0

    // A hand: orange-red like the ball, but dim (value 0.65), next to a bright orange-red ball.
    private val handAndBall =
        scene(
            120,
            100,
            listOf(
                ball(30.0, 50.0, 166, 70, 40), // hand, value 0.65
                ball(90.0, 50.0, 255, 110, 60), // ball glow, value 1
            ),
        )

    private fun dimPatch() = scene(100, 100, listOf(ball(50.0, 50.0, 166, 70, 40)))

    @Test
    fun ignoresADimBlobOfTheBallHueAndFindsTheBrightOne() {
        // Starting at the hand, the search must not settle there.
        val blob = findBlob(handAndBall, orange, 36.0, 50.0, BlobOptions(windowRadiusPx = 14.0))
        assertTrue(blob == null || Math.abs(blob.xPx - 30) > 10)
    }

    @Test
    fun findsTheBrightBallWhenTheSearchStartsNearIt() {
        assertEquals(90.0, findBlob(handAndBall, orange, 84.0, 50.0)!!.xPx, 0.5)
    }

    @Test
    fun theBrightnessFloorAppliesFrom8And45InclusiveNotAt7Or46AndToHuesGivenAs376() {
        fun dim(hueDeg: Double) = findBlob(dimPatch(), hueDeg, 52.0, 50.0, BlobOptions(hueToleranceDeg = 180.0))
        assertNull(dim(8.0))
        assertNull(dim(45.0))
        assertNull(dim(376.0)) // 16 degrees
        assertNotNull(dim(7.0))
        assertNotNull(dim(46.0))
    }

    @Test
    fun aLargerMinValueWinsASmallerOneCannotRelaxTheFloor() {
        assertNull(findBlob(dimPatch(), orange, 52.0, 50.0, BlobOptions(minValue = 0.3)))
        assertNotNull(findBlob(dimPatch(), orange, 52.0, 50.0, BlobOptions(minValue = 0.3, brightMinValue = 0.0)))
    }

    @Test
    fun takesCustomHueRanges() {
        val opts = BlobOptions(brightHueRangesDeg = listOf(100.0 to 120.0))
        assertNotNull(findBlob(dimPatch(), orange, 52.0, 50.0, opts))
    }

    @Test
    fun findsTheDimBlobWhenBrightMinValueIs0() {
        val blob = findBlob(handAndBall, orange, 36.0, 50.0, BlobOptions(brightMinValue = 0.0))
        assertEquals(30.0, blob!!.xPx, 0.5)
    }

    @Test
    fun theFloorAppliesToBlueTooADimBlueVioletPatchIsNotTheBall() {
        val img =
            scene(
                120,
                100,
                listOf(
                    ball(30.0, 50.0, 80, 60, 170), // glow on a shirt, value 0.67
                    ball(90.0, 50.0, 60, 100, 255), // ball glow
                ),
            )
        val blob = findBlob(img, 235.0, 36.0, 50.0, BlobOptions(windowRadiusPx = 14.0))
        assertTrue(blob == null || Math.abs(blob.xPx - 30) > 10)
    }

    @Test
    fun leavesPureRedAloneItsDimGlowStillCounts() {
        val dimRed = scene(100, 100, listOf(ball(50.0, 50.0, 170, 0, 0))) // value 0.67
        assertEquals(50.0, findBlob(dimRed, 0.0, 52.0, 50.0)!!.xPx, 0.5)
    }

    @Test
    fun findsTheCenterOfABallFromAPredictionAFewPixelsOff() {
        val blob = findBlob(scene(100, 100, listOf(ball(50.4, 40.2, 0, 230, 0))), green, 58.0, 46.0)
        assertNotNull(blob)
        assertEquals(50.4, blob!!.xPx, 0.5)
        assertEquals(40.2, blob.yPx, 0.5)
    }

    @Test
    fun reportsFrameCoordinatesWhenTheImageIsAPieceOfTheFrame() {
        val img = scene(80, 80, listOf(ball(1000.0, 500.0, 0, 230, 0)), 960, 460)
        val blob = findBlob(img, green, 1006.0, 505.0)
        assertEquals(1000.0, blob!!.xPx, 0.5)
        assertEquals(500.0, blob.yPx, 0.5)
    }

    @Test
    fun isNullWhenNothingOfThatColorIsThere() {
        assertNull(findBlob(scene(100, 100, listOf(ball(50.0, 50.0, 230, 0, 0))), green, 50.0, 50.0)) // a red ball
    }

    @Test
    fun ignoresTheWhiteCoreAndADimBackground() {
        assertNull(findBlob(scene(60, 60, emptyList()), green, 30.0, 30.0))
    }

    @Test
    fun staysOnTheBallNearestThePredictionNotASameColoredOneAtTheEdge() {
        val img = scene(200, 100, listOf(ball(60.0, 50.0, 0, 230, 0), ball(150.0, 50.0, 0, 230, 0)))
        val near = findBlob(img, green, 62.0, 52.0)!!
        assertTrue(near.xPx > 55)
        assertTrue(near.xPx < 66)
    }

    @Test
    fun aNeighborOfADifferentHueDoesNotMoveIt() {
        val img = scene(120, 100, listOf(ball(50.0, 50.0, 0, 230, 0), ball(75.0, 50.0, 0, 80, 230)))
        assertEquals(50.0, findBlob(img, green, 50.0, 50.0)!!.xPx, 0.5)
    }

    @Test
    fun handlesHueAcrossTheZeroWrap() {
        val img = scene(100, 100, listOf(ball(50.0, 50.0, 230, 0, 20))) // red, hue about 355 degrees
        assertEquals(50.0, findBlob(img, 5.0, 52.0, 48.0)!!.xPx, 0.5)
    }

    @Test
    fun worksAtTheEdgeOfTheImage() {
        val img = scene(60, 60, listOf(ball(4.0, 30.0, 0, 230, 0)))
        assertNotNull(findBlob(img, green, 8.0, 30.0, BlobOptions(minPixels = 4)))
    }
}
