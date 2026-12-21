package dev.jtrack.app.pipeline

import org.junit.Assert.assertEquals
import org.junit.Test

class BeepDelayTest {
    @Test
    fun aPeakFoundAtOnceWaitsForTheRestOfTheDelay() {
        assertEquals(140L, beepWaitMs(150, apexSec = 2.0, detectedSec = 2.01))
    }

    @Test
    fun aPeakFoundLateWaitsLessOrNotAtAll() {
        assertEquals(20L, beepWaitMs(150, apexSec = 2.0, detectedSec = 2.13))
        assertEquals(0L, beepWaitMs(150, apexSec = 2.0, detectedSec = 2.3))
    }

    @Test
    fun offNeverWaits() {
        assertEquals(0L, beepWaitMs(0, apexSec = 2.0, detectedSec = 2.0))
        assertEquals(0L, beepWaitMs(0, apexSec = 2.0, detectedSec = 1.98))
    }

    @Test
    fun aPeakFoundBeforeItsApexWaitsForTheApexPlusTheDelay() {
        assertEquals(170L, beepWaitMs(150, apexSec = 2.0, detectedSec = 1.98))
    }
}
