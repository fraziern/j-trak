package dev.jtrack.core.detect

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer

/** A frame whose Y is `yAt(x, y)` and whose chroma is constant (u, v), on stride-2 chroma planes like a phone. */
private fun frame(
    w: Int,
    h: Int,
    u: Int = 128,
    v: Int = 128,
    yAt: (Int, Int) -> Int,
): YuvFrame {
    val yBytes = ByteArray(w * h) { yAt(it % w, it / w).toByte() }
    val cw = w / 2
    val ch = h / 2
    // Interleaved like NV21-backed planes: pixel stride 2, row stride w
    val uBytes = ByteArray(w * ch) { u.toByte() }
    val vBytes = ByteArray(w * ch) { v.toByte() }
    return YuvFrame(
        w,
        h,
        YuvPlane(ByteBuffer.wrap(yBytes), w, 1),
        YuvPlane(ByteBuffer.wrap(uBytes), w, 2),
        YuvPlane(ByteBuffer.wrap(vBytes), w, 2),
    ).also { check(cw * 2 == w) }
}

private fun rgbAt(
    chw: FloatArray,
    size: Int,
    x: Int,
    y: Int,
): List<Double> {
    val plane = size * size
    val i = y * size + x
    return listOf(chw[i], chw[plane + i], chw[2 * plane + i]).map { Math.round(it * 255.0).toDouble() }
}

class YuvPreprocessTest {
    @Test
    fun grayFrameFillsTheScaledRegionAndPadsTheRestWith114() {
        val lb = computeLetterbox(8, 4, 8) // scale 1: 8x4 image, 2 rows of padding above and below
        val out = yuvToLetterboxChw(frame(8, 4) { _, _ -> 200 }, 0, lb)
        assertEquals(listOf(114.0, 114.0, 114.0), rgbAt(out, 8, 3, 0))
        assertEquals(listOf(114.0, 114.0, 114.0), rgbAt(out, 8, 3, 7))
        assertEquals(listOf(200.0, 200.0, 200.0), rgbAt(out, 8, 3, 2))
        assertEquals(listOf(200.0, 200.0, 200.0), rgbAt(out, 8, 7, 5))
    }

    @Test
    fun chromaGivesColor() {
        val lb = computeLetterbox(8, 4, 8)
        // BT.601 full range: Y 76, U 85, V 255 is red
        val red = yuvToLetterboxChw(frame(8, 4, u = 85, v = 255) { _, _ -> 76 }, 0, lb)
        val (r, g, b) = rgbAt(red, 8, 4, 3)
        assertEquals(254.0, r, 2.0)
        assertEquals(0.0, g, 3.0)
        assertEquals(0.0, b, 3.0)
    }

    @Test
    fun limitedRangeStretchesBlackAndWhite() {
        val lb = computeLetterbox(8, 4, 8)
        assertEquals(
            listOf(0.0, 0.0, 0.0),
            rgbAt(yuvToLetterboxChw(frame(8, 4) { _, _ -> 16 }, 0, lb, YuvColorSpace.BT601_LIMITED), 8, 2, 3),
        )
        assertEquals(
            listOf(255.0, 255.0, 255.0),
            rgbAt(yuvToLetterboxChw(frame(8, 4) { _, _ -> 235 }, 0, lb, YuvColorSpace.BT601_LIMITED), 8, 2, 3),
        )
    }

    /** Bright pixel at raw (7, 0), the top-right corner of an 8x4 frame, on a dark background. */
    private val marker = frame(8, 4) { x, y -> if (x == 7 && y == 0) 255 else 0 }

    private fun brightest(
        out: FloatArray,
        size: Int,
    ): Pair<Int, Int> {
        var best = -1f
        var at = 0 to 0
        for (y in 0 until size) {
            for (x in 0 until size) {
                val v = out[y * size + x]
                if (y * size + x >= 0 && v > best && out[y * size + x] != 114f / 255f) {
                    best = v
                    at = x to y
                }
            }
        }
        return at
    }

    @Test
    fun rotation0KeepsTheCornerWhereItIs() {
        val lb = computeLetterbox(8, 4, 8)
        assertEquals(7 to 2, brightest(yuvToLetterboxChw(marker, 0, lb), 8))
    }

    @Test
    fun rotation180MovesTheCornerToBottomLeft() {
        val lb = computeLetterbox(8, 4, 8)
        assertEquals(0 to 5, brightest(yuvToLetterboxChw(marker, 180, lb), 8))
    }

    @Test
    fun rotation90ClockwiseMovesTopRightToBottomRight() {
        // Upright frame is 4x8: raw top-right (7, 0) turns clockwise to bottom-right (3, 7)
        val lb = computeLetterbox(4, 8, 8) // 4 wide, 8 tall: pad 2 columns left and right
        assertEquals(2 + 3 to 7, brightest(yuvToLetterboxChw(marker, 90, lb), 8))
    }

    @Test
    fun rotation270MovesTopRightToTopLeft() {
        val lb = computeLetterbox(4, 8, 8)
        assertEquals(2 + 0 to 0, brightest(yuvToLetterboxChw(marker, 270, lb), 8))
    }

    @Test
    fun uprightSizeSwapsForQuarterTurns() {
        assertEquals(720, uprightWidth(1280, 720, 90))
        assertEquals(1280, uprightHeight(1280, 720, 90))
        assertEquals(1280, uprightWidth(1280, 720, 180))
    }

    @Test
    fun downscalingAveragesInsteadOfAliasing() {
        // Alternating 0/255 columns scaled 2x down (16 -> 8) average to mid gray under bilinear sampling
        val lb = computeLetterbox(16, 8, 8)
        val out = yuvToLetterboxChw(frame(16, 8) { x, _ -> if (x % 2 == 0) 0 else 255 }, 0, lb)
        assertEquals(127.5, rgbAt(out, 8, 4, 4)[0], 1.0)
    }

    @Test
    fun reusesTheOutputBufferAndRejectsBadArguments() {
        val lb = computeLetterbox(8, 4, 8)
        val buf = FloatArray(3 * 64)
        assertEquals(buf, yuvToLetterboxChw(frame(8, 4) { _, _ -> 0 }, 0, lb, out = buf))
        val bad = runCatching { yuvToLetterboxChw(frame(8, 4) { _, _ -> 0 }, 45, lb) }.exceptionOrNull()
        assertEquals(IllegalArgumentException::class.java, bad?.javaClass)
    }

    @Test
    fun aLetterboxerRebuildsItsTablesWhenTheRotationOrStridesChange() {
        val boxer = YuvLetterboxer()
        val lb = computeLetterbox(8, 4, 8)
        val first = boxer.convert(marker, 0, lb).copyOf()
        // Same frame, another rotation, through the same instance (a stale table would repeat the first result)
        val lb90 = computeLetterbox(4, 8, 8)
        val turned = boxer.convert(marker, 90, lb90)
        assertEquals(7 to 2, brightest(first, 8))
        assertEquals(2 + 3 to 7, brightest(turned, 8))
        // A frame with wider row strides (a padded camera buffer), same pixels
        val padded = framePadded(8, 4, 12) { x, y -> if (x == 7 && y == 0) 255 else 0 }
        assertEquals(7 to 2, brightest(boxer.convert(padded, 0, lb), 8))
    }

    private fun framePadded(
        w: Int,
        h: Int,
        stride: Int,
        yAt: (Int, Int) -> Int,
    ): YuvFrame {
        val y = ByteArray(stride * h) { i -> if (i % stride >= w) 0 else yAt(i % stride, i / stride).toByte() }
        val c = ByteArray(stride * (h / 2)) { 128.toByte() }
        return YuvFrame(
            w,
            h,
            YuvPlane(ByteBuffer.wrap(y), stride, 1),
            YuvPlane(ByteBuffer.wrap(c), stride, 2),
            YuvPlane(ByteBuffer.wrap(c.copyOf()), stride, 2),
        )
    }
}
