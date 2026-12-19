package dev.jtrack.core.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MedianOptionsTest {
    @Test
    fun medianIsTheMiddleValueOrTheMeanOfTheMiddleTwo() {
        assertEquals(5.0, median(listOf(9.0, 1.0, 5.0)), 0.0)
        assertEquals(3.0, median(listOf(10.0, 1.0, 4.0, 2.0)), 0.0) // sorted as numbers, not as text
    }

    @Test
    fun medianOfNothingIsZeroAndTheInputIsKept() {
        assertEquals(0.0, median(emptyList()), 0.0)
        val values = listOf(3.0, 1.0, 2.0)
        median(values)
        assertEquals(listOf(3.0, 1.0, 2.0), values)
    }

    @Test
    fun requireNumberRejectsNegativeNaNInfiniteAndZeroUnlessAllowed() {
        for (bad in listOf(-1.0, Double.NaN, Double.POSITIVE_INFINITY, 0.0)) {
            assertThrows(IllegalArgumentException::class.java) { requireNumber("aPx", bad) }
        }
        assertEquals(0.0, requireNumber("aPx", 0.0, true), 0.0)
        assertEquals(3.0, requireNumber("aPx", 3.0), 0.0)
    }

    @Test
    fun theMessageNamesTheOptionAndPrintsTheNumberLikeJavaScript() {
        val options = linkedMapOf("aPx" to 1.0, "bPx" to -2.0)
        val e = assertThrows(IllegalArgumentException::class.java) { requireNumbers(options) }
        assertEquals("bPx must be positive: -2", e.message)
        assertEquals("NaN", jsNumberToString(Double.NaN))
        assertEquals("0.25", jsNumberToString(0.25))
        assertEquals("Infinity", jsNumberToString(Double.POSITIVE_INFINITY))
    }
}
