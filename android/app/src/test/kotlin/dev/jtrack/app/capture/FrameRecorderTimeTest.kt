package dev.jtrack.app.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun keepsSampleDropsTheLastRoundsLeftoverFrameAndWaitsForAKeyFrame() {
        val start = 100_000_000_000L
        // The room-1 round: its first sample was the bookshelf round's, 38 s old (and the encoder's key frame).
        assertFalse(keepsSample(start - 38_000_000_000L, start, isKeyFrame = true, wroteAny = false, samplesSeen = 0))
        // The next samples are predicted from it: dropped until a key frame.
        assertFalse(keepsSample(start + 16_000_000L, start, isKeyFrame = false, wroteAny = false, samplesSeen = 1))
        assertTrue(keepsSample(start + 33_000_000L, start, isKeyFrame = true, wroteAny = false, samplesSeen = 2))
        assertTrue(keepsSample(start + 50_000_000L, start, isKeyFrame = false, wroteAny = true, samplesSeen = 3))
    }

    @Test
    fun keepsSampleKeepsARoundWithoutALeftoverWhole() {
        val start = 100_000_000_000L
        assertTrue(keepsSample(start + 1L, start, isKeyFrame = true, wroteAny = false, samplesSeen = 0))
        assertTrue(keepsSample(start + 16_000_000L, start, isKeyFrame = false, wroteAny = true, samplesSeen = 1))
        assertTrue(keepsSample(start, start, isKeyFrame = true, wroteAny = false, samplesSeen = 0))
    }

    @Test
    fun keepsSampleChecksOnlyTheFirstSamplesSoAClockBehindCannotEmptyTheFile() {
        // A phone whose sample clock runs behind the start's: every sample looks early.
        val start = 100_000_000_000L
        val early = start - 5_000_000_000L
        for (seen in 0 until MAX_LEFTOVER_SAMPLES) {
            assertFalse(keepsSample(early, start, isKeyFrame = true, wroteAny = false, samplesSeen = seen))
        }
        assertFalse(keepsSample(early, start, isKeyFrame = false, wroteAny = false, samplesSeen = MAX_LEFTOVER_SAMPLES))
        assertTrue(keepsSample(early, start, isKeyFrame = true, wroteAny = false, samplesSeen = MAX_LEFTOVER_SAMPLES + 1))
    }
}
