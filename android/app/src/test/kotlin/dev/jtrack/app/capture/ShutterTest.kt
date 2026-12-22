package dev.jtrack.app.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShutterTest {
    @Test
    fun matchedIsoKeepsExposureTimesIso() {
        // Auto at 1/60 s and ISO 600 -> 1/100 s needs ISO 1000.
        assertEquals(1000, matchedIso(16_666_667, 600, 10_000_000, 50, 3200))
    }

    @Test
    fun matchedIsoStopsAtTheSensorLimits() {
        assertEquals(3200, matchedIso(33_333_333, 2000, 2_000_000, 50, 3200))
        assertEquals(50, matchedIso(1_000_000, 50, 10_000_000, 50, 3200))
    }

    @Test
    fun choicesStepAndName() {
        assertEquals(100, shutterStep(0, 1))
        assertNull(shutterStep(0, -1))
        assertNull(shutterStep(500, 1))
        assertEquals("Auto", shutterText(0))
        assertEquals("1/250", shutterText(250))
        assertEquals(10_000_000L, shutterNs(100))
        assertNull(shutterNs(0))
    }
}
