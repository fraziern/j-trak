package dev.jtrack.core.detect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

class BallClassesTest {
    @Test
    fun matchTheWebAppsClassList() {
        // The single source, shared with the web app: shared/ballClasses.json (tests run in android/core)
        val json = File("../../shared/ballClasses.json").readText()
        val names = Regex("\"([^\"]+)\"").findAll(json).map { it.groupValues[1] }.toList()
        assertEquals(names, ballColorNames)
        assertEquals(listOf("red", "green", "blue", "unknown"), ballColorNames.take(4))
    }

    @Test
    fun everyClassButUnknownHasAnIdentity() {
        assertEquals(ballColorNames.size - 1, identityClassIds.size)
        assertFalse(identityClassIds.contains(ballColorNames.indexOf(UNKNOWN_BALL_NAME)))
        assertEquals(listOf(0, 1, 2), identityClassIds.take(3))
    }
}
