package dev.jtrack.app.pipeline

import android.media.AudioManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InterruptionsTest {
    @Test
    fun aCameraIsStalledFiveSecondsAfterItsLastPicture() {
        val last = 1_000_000_000L
        assertFalse(cameraStalled(last, last + 4_900_000_000L))
        assertTrue(cameraStalled(last, last + 5_000_000_000L))
    }

    @Test
    fun aCameraThatIsStillOpeningIsNotStalled() {
        assertFalse(cameraStalled(0, 60_000_000_000L))
    }

    @Test
    fun aCallIsNoticedOnceWhenItIsAnswered() {
        val watch = CallWatch()
        assertFalse(watch.started(AudioManager.MODE_NORMAL))
        assertFalse(watch.started(AudioManager.MODE_RINGTONE))
        assertTrue(watch.started(AudioManager.MODE_IN_CALL))
        assertFalse(watch.started(AudioManager.MODE_IN_CALL))
        assertFalse(watch.started(AudioManager.MODE_NORMAL))
        assertTrue(watch.started(AudioManager.MODE_IN_COMMUNICATION)) // a call in another app
    }

    @Test
    fun aCallThatWasAlreadyGoingEndsNothing() {
        val watch = CallWatch()
        assertFalse(watch.started(AudioManager.MODE_IN_CALL))
        assertFalse(watch.started(AudioManager.MODE_IN_CALL))
    }
}
