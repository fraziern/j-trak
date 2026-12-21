package dev.jtrack.app.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrameRecorderTimeTest {
    @Test
    fun firstFrameLogSecIsTheVideoStartOnTheLogClock() {
        // The checked-shirt round: the video's first frame came 26.125 s into the log.
        assertEquals(26.125, firstFrameLogSec(1_026_125_000_000L, 1_000_000_000_000L)!!, 1e-9)
    }

    @Test
    fun firstFrameLogSecIsNullWithoutBothTimes() {
        assertNull(firstFrameLogSec(null, 1L))
        assertNull(firstFrameLogSec(1L, null))
    }

    @Test
    fun framesPerSecCountsTheGapsBetweenFrames() {
        assertEquals(60.0, framesPerSec(61, 0L, 1_000_000_000L)!!, 1e-9)
        assertEquals(30.0, framesPerSec(31, 5_000_000_000L, 6_000_000_000L)!!, 1e-9)
    }

    @Test
    fun framesPerSecIsNullWithTooFewFrames() {
        assertNull(framesPerSec(1, 0L, 0L))
        assertNull(framesPerSec(5, 10L, 10L))
        assertNull(framesPerSec(5, null, 10L))
    }
}
