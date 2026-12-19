package dev.jtrack.core

import org.junit.Assert.assertEquals
import org.junit.Test

class CoreInfoTest {
    @Test
    fun nameIsStable() {
        assertEquals("jtrack-core", CoreInfo.NAME)
    }
}
