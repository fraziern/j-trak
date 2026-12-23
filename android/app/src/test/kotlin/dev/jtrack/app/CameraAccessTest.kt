package dev.jtrack.app

import org.junit.Assert.assertEquals
import org.junit.Test

class CameraAccessTest {
    @Test
    fun aRefusalCanBeAskedAgainUntilTheSystemSaysNo() {
        assertEquals(CameraAccess.GRANTED, accessAfterAnswer(granted = true, canAskAgain = false, before = CameraAccess.ASK))
        assertEquals(CameraAccess.DENIED, accessAfterAnswer(granted = false, canAskAgain = true, before = CameraAccess.ASK))
        assertEquals(CameraAccess.BLOCKED, accessAfterAnswer(granted = false, canAskAgain = false, before = CameraAccess.DENIED))
    }

    @Test
    fun dismissingTheFirstQuestionIsNotABlock() {
        val dismissed = accessAfterAnswer(granted = false, canAskAgain = false, before = CameraAccess.ASK)
        assertEquals(CameraAccess.DENIED, dismissed)
        assertEquals(CameraAccess.DENIED, accessOnStart(granted = false, canAskAgain = false, before = dismissed))
    }

    @Test
    fun theFirstStartGivesTheReasonBeforeAsking() {
        assertEquals(CameraAccess.ASK, accessOnStart(granted = false, canAskAgain = false, before = CameraAccess.GRANTED))
        assertEquals(CameraAccess.DENIED, accessOnStart(granted = false, canAskAgain = true, before = CameraAccess.GRANTED))
    }

    @Test
    fun comingBackKeepsABlockAndSeesAGrant() {
        assertEquals(CameraAccess.BLOCKED, accessOnStart(granted = false, canAskAgain = false, before = CameraAccess.BLOCKED))
        assertEquals(CameraAccess.GRANTED, accessOnStart(granted = true, canAskAgain = false, before = CameraAccess.BLOCKED))
    }
}
