package dev.jtrack.core.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Port of `src/game/ballCount.test.ts`. */
class BallCountTest {
    @Test
    fun parsesBallCountsFromNumbersOrMenuText() {
        assertEquals(4, parseBallCount(4))
        assertEquals(5, parseBallCount("5"))
        assertEquals(3, parseBallCount("4d"))
        assertEquals(3, parseBallCount("4.5"))
        assertEquals(4, parseBallCount("4.0"))
        assertEquals(3, parseBallCount(" 3 "))
    }

    @Test
    fun givesTheDefaultForAnythingElse() {
        for (bad in listOf<Any?>(2, 6, 3.5, "", "four", null, Double.NaN, emptyMap<String, String>())) {
            assertEquals(DEFAULT_BALL_COUNT, parseBallCount(bad))
        }
        assertTrue(isBallCount(4))
    }

    @Test
    fun reportsAMismatchOnlyAfterItHasLasted() {
        val w = BallCountWatch()
        assertNull(w.update(0.0, 4, 5, true))
        assertNull(w.update(MISMATCH_SEC - 0.1, 4, 5, true))
        assertEquals(-1, w.update(MISMATCH_SEC, 4, 5, true))
        assertEquals(1, w.update(MISMATCH_SEC + 3, 6, 5, true))
    }

    @Test
    fun startsOverWhenTheCountMatchesOrNothingIsMoving() {
        val w = BallCountWatch()
        w.update(0.0, 4, 5, true)
        assertNull(w.update(1.0, 5, 5, true)) // matched: the clock restarts
        assertNull(w.update(1.5, 4, 5, true))
        assertNull(w.update(3.0, 4, 5, true)) // 1.5 s since the new mismatch
        assertEquals(-1, w.update(3.6, 4, 5, true))
        assertNull(w.update(4.0, 0, 5, false)) // not juggling: no report
        assertNull(w.update(4.5, 4, 5, true)) // and the clock restarted
    }

    @Test
    fun startsOverWhenTheClipSeeksOrLoopsBack() {
        val w = BallCountWatch()
        w.update(10.0, 4, 5, true)
        assertEquals(-1, w.update(12.0, 4, 5, true))
        assertNull(w.update(1.0, 4, 5, true)) // jumped back to 1 s
        assertEquals(-1, w.update(1 + MISMATCH_SEC, 4, 5, true))
    }

    @Test
    fun resetClearsARunningMismatch() {
        val w = BallCountWatch()
        w.update(0.0, 3, 5, true)
        w.reset()
        assertNull(w.update(MISMATCH_SEC, 3, 5, true))
    }

    @Test
    fun saysMissingAndExtraBalls() {
        assertEquals("5 of 5 balls", ballCountText(5, 5))
        assertEquals("4 of 5 balls (1 missing)", ballCountText(4, 5))
        assertEquals("2 of 5 balls (3 missing)", ballCountText(2, 5))
        assertEquals("4 of 3 balls (1 extra)", ballCountText(4, 3))
    }

    private fun BallColorCounter.frames(
        colors: List<Int>,
        n: Int,
    ) = repeat(n) { observe(colors) }

    @Test
    fun theColorCountIsTheOneSeenOnMostFrames() {
        val c = BallColorCounter()
        c.frames(listOf(0, 1, 2, 4), 100)
        c.frames(listOf(0, 1, 2), 20) // a ball lost for a moment
        c.frames(listOf(0, 1, 2, 4, 5, 6), 5) // a stray color
        assertEquals(4, c.detected(3))
    }

    @Test
    fun countsAColorOnceHoweverManyTracksHaveIt() {
        val c = BallColorCounter()
        c.frames(listOf(0, 0, 1, 2), 60)
        assertEquals(3, c.detected(5))
    }

    @Test
    fun keepsTo3To5() {
        val c = BallColorCounter()
        c.frames(listOf(0, 1, 2, 4, 5, 6), 60)
        assertEquals(5, c.detected(3))
    }

    @Test
    fun usesTheFallbackWithTooFewFramesTooFewColorsOrNothingSeen() {
        val few = BallColorCounter()
        few.frames(listOf(0, 1, 2, 4), 5)
        assertEquals(3, few.detected(3))
        val two = BallColorCounter()
        two.frames(listOf(0, 1), 100)
        assertEquals(4, two.detected(4))
        assertEquals(5, BallColorCounter().detected(5))
    }

    @Test
    fun startsAgainAfterAReset() {
        val c = BallColorCounter()
        c.frames(listOf(0, 1, 2, 4), 60)
        c.reset()
        assertEquals(3, c.detected(3))
        assertFalse(isBallCount(2))
    }
}
