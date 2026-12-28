package dev.jtrack.app.capture

import org.junit.Assert.assertEquals
import org.junit.Test

class ClipClockTest {
    @Test
    fun framesKeepTheClipsSpacingFromTheStartOfThePass() {
        val clock = ClipClock()
        clock.newPass(1_000_000_000L)
        assertEquals(1_000_000_000L, clock.timestampNs(40_000)) // the first frame is due at once
        assertEquals(1_016_000_000L, clock.timestampNs(56_000))
    }

    @Test
    fun aNewPassNeverGoesBackInTime() {
        val clock = ClipClock()
        clock.newPass(0L)
        clock.timestampNs(0)
        clock.timestampNs(1_000_000)
        clock.newPass(999_000_000L) // the last frame was handed over a little early
        assertEquals(1_016_666_667L, clock.timestampNs(0))
        clock.newPass(5_000_000_000L) // the decoder took a while to start again
        assertEquals(5_000_000_000L, clock.timestampNs(0))
    }
}
