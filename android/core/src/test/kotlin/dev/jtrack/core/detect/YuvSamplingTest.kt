package dev.jtrack.core.detect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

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
