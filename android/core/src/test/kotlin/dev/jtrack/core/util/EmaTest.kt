package dev.jtrack.core.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmaTest {
    @Test
    fun firstSampleInitializesThenSmooths() {
        val ema = Ema(0.5)
        assertTrue(ema.value.isNaN())
        assertEquals(10.0, ema.add(10.0), 0.0)
        assertEquals(15.0, ema.add(20.0), 1e-12)
        ema.reset()
        assertTrue(ema.value.isNaN())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsBadAlpha() {
        Ema(0.0)
    }
}
