package dev.jtrack.core.detect

import org.junit.Assert.assertEquals
import org.junit.Test

class OrientationTest {
    @Test
    fun frontCameraAddsTheDisplayRotation() {
        // The Fold's front camera: sensor 270; landscape displays are rotation 90 and 270
        assertEquals(0, uprightRotationDeg(270, 90, true))
        assertEquals(180, uprightRotationDeg(270, 270, true))
        assertEquals(270, uprightRotationDeg(270, 0, true))
    }

    @Test
    fun backCameraSubtractsIt() {
        assertEquals(0, uprightRotationDeg(90, 90, false))
        assertEquals(180, uprightRotationDeg(90, 270, false))
        assertEquals(90, uprightRotationDeg(90, 0, false))
    }
}
