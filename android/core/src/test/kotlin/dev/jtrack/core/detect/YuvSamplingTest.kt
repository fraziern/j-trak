package dev.jtrack.core.detect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import kotlin.random.Random

private fun solid(
    w: Int,
    h: Int,
    y: Int,
    u: Int,
    v: Int,
    yAt: ((Int, Int) -> Int)? = null,
): YuvFrame {
    val yBytes = ByteArray(w * h) { (yAt?.invoke(it % w, it / w) ?: y).toByte() }
    val uBytes = ByteArray(w * (h / 2)) { u.toByte() }
    val vBytes = ByteArray(w * (h / 2)) { v.toByte() }
    return YuvFrame(
        w,
        h,
        YuvPlane(ByteBuffer.wrap(yBytes), w, 1),
        YuvPlane(ByteBuffer.wrap(uBytes), w, 2),
        YuvPlane(ByteBuffer.wrap(vBytes), w, 2),
    )
}

class YuvSamplingTest {
    @Test
    fun uprightArgbRotatesAndScales() {
        // Raw 8x4 frame with one bright pixel at the top-right; turned 90 degrees it lands bottom-right of 4x8
        val frame = solid(8, 4, 0, 128, 128) { x, y -> if (x == 7 && y == 0) 255 else 0 }
        val argb = yuvToUprightArgb(frame, 90, 4, 8)
        assertEquals(0xFFFFFFFF.toInt(), argb[7 * 4 + 3])
        assertEquals(0xFF000000.toInt(), argb[0])
        val half = yuvToUprightArgb(frame, 0, 4, 2)
        assertEquals(4 * 2, half.size)
    }

    /** Noise in the layout Camera2 gives: padded lines, U and V interleaved, and the last line without its padding. */
    private fun cameraFrame(
        w: Int,
        h: Int,
        seed: Int,
    ): YuvFrame {
        val rnd = Random(seed)
        val stride = w + 6
        val uv = rnd.nextBytes(stride * (h / 2 - 1) + w)
        val v = ByteBuffer.wrap(uv, 1, uv.size - 1).slice()
        return YuvFrame(
            w,
            h,
            YuvPlane(ByteBuffer.wrap(rnd.nextBytes(stride * (h - 1) + w)), stride, 1),
            YuvPlane(ByteBuffer.wrap(uv), stride, 2),
            YuvPlane(v, stride, 2),
        )
    }

    @Test
    fun everyPixelOfThePictureIsTheFramesOwn() {
        val frame = cameraFrame(128, 72, seed = 5)
        for (cs in YuvColorSpace.entries) {
            for (rotation in listOf(0, 90, 180, 270)) {
                val uw = uprightWidth(128, 72, rotation)
                val uh = uprightHeight(128, 72, rotation)
                for ((w, h) in listOf(uw to uh, uw / 2 to uh / 2, 50 to 31)) {
                    val argb = yuvToUprightArgb(frame, rotation, w, h, cs)
                    for (i in argb.indices) {
                        val ux = (i % w) * uw / w
                        val uy = (i / w) * uh / h
                        val rx = uprightToRawX(ux, uy, 128, rotation)
                        val ry = uprightToRawY(ux, uy, 72, rotation)
                        val expected = rawArgb(frame, rx, ry, cs)
                        assertEquals("$cs turned $rotation, ${w}x$h, pixel $i", expected, argb[i])
                    }
                }
            }
        }
        assertEquals("the frame's own buffer must not move", 0, frame.y.buffer.position())
    }

    @Test
    fun readsTheColorOfABoxInUprightPixels() {
        val red = solid(32, 16, 76, 85, 255)
        val s = sampleYuvBoxColor(red, 0, Box(4.0, 4.0, 20.0, 12.0))
        assertNotNull(s)
        assertTrue((s?.hueDeg ?: 99.0) < 8 || (s?.hueDeg ?: 0.0) > 352)
        // Turned a quarter turn the same frame is 16x32 upright; the box still lies inside it
        assertNotNull(sampleYuvBoxColor(red, 90, Box(2.0, 8.0, 14.0, 24.0)))
    }

    @Test
    fun grayAndEmptyBoxesGiveNull() {
        val gray = solid(32, 16, 128, 128, 128)
        assertNull(sampleYuvBoxColor(gray, 0, Box(4.0, 4.0, 20.0, 12.0)))
        assertNull(sampleYuvBoxColor(gray, 0, Box(100.0, 100.0, 120.0, 120.0)))
    }
}
