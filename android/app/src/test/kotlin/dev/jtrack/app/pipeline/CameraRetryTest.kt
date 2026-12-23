package dev.jtrack.app.pipeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraRetryTest {
    @Test
    fun theCameraIsOnlyTakenBackInUseAndAfterTheWait() {
        assertFalse(mayReopen(inUse = true, nowNs = 5, untilNs = 10))
        assertTrue(mayReopen(inUse = true, nowNs = 10, untilNs = 10))
        assertFalse(mayReopen(inUse = false, nowNs = 1_000, untilNs = 10))
    }

    @Test
    fun theTextSaysWhatThePlayerCanDo() {
        assertEquals("gone; trying again", lostCameraText("gone", inUse = true))
        assertEquals("gone; touch J-Trak to use it here", lostCameraText("gone", inUse = false))
    }
}
