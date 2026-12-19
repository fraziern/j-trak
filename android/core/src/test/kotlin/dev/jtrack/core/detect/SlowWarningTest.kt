package dev.jtrack.core.detect

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SlowWarningTest {
    @Test
    fun saysNothingForAFastDetector() {
        assertNull(slowDetectorWarning(36.0, 100))
        assertNull(slowDetectorWarning(SLOW_ROUND_TRIP_MS, 100))
    }

    @Test
    fun warnsForASlowOneWithTheTime() {
        val text = slowDetectorWarning(170.4, 100)
        assertTrue(text.orEmpty().contains("170 ms"))
        assertNotNull(slowDetectorWarning(SLOW_ROUND_TRIP_MS + 1, 100))
    }

    @Test
    fun waitsForEnoughRounds() {
        assertNull(slowDetectorWarning(160.0, MIN_ROUNDS_FOR_WARNING - 1))
        assertNotNull(slowDetectorWarning(160.0, MIN_ROUNDS_FOR_WARNING))
    }

    @Test
    fun saysNothingWithoutAMeasurement() {
        assertNull(slowDetectorWarning(Double.NaN, 100))
        assertNull(slowDetectorWarning(200.0, 0))
    }
}
