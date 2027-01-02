package dev.jtrack.core.detect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val HEIGHT_PX = 720.0

/** Detections per second. */
private const val RATE = 20

private fun ball(
    x: Double,
    y: Double,
) = Detection(Box(x - 20, y - 20, x + 20, y + 20), 0.9, 0)

class HoldWatchTest {
    private val watch = HoldWatch()
    private val left = ball(400.0, 200.0)
    private val right = ball(800.0, 220.0)
    private val third = ball(840.0, 260.0)

    /** Feeds [balls] (by detection number) for the numbers [range], and returns the holds reported, by number. */
    private fun feed(
        range: IntRange,
        balls: (Int) -> List<Detection>,
    ): Map<Int, List<HeldBall>> =
        range
            .mapNotNull { i -> watch.onDetections(i.toDouble() / RATE, balls(i), HEIGHT_PX)?.let { i to it } }
            .toMap()

    @Test
    fun twoBallsHeldStillAreReportedOnceAfterASecond() {
        val holds = feed(0..100) { listOf(left, right) }
        assertEquals(setOf(RATE), holds.keys)
        assertEquals(listOf(HeldBall(400.0, 200.0), HeldBall(800.0, 220.0)), holds[RATE])
    }

    @Test
    fun jitterIsAveragedOut() {
        val holds = feed(0..19 + 2) { i -> listOf(ball(400.0 + if (i % 2 == 0) 5 else -5, 200.0), right) }
        assertEquals(400.0, holds.values.single()[0].xPx, 0.5)
    }

    @Test
    fun movingBallsAreNotHeld() {
        assertEquals(0, feed(0..100) { i -> listOf(ball(200.0 + 5 * i, 200.0), right) }.size)
    }

    @Test
    fun ballsInTheLowerHalfDoNotCount() {
        assertEquals(0, feed(0..50) { listOf(left, ball(800.0, 500.0)) }.size)
        assertEquals(2, feed(51..100) { listOf(left, right, ball(600.0, 500.0)) }.values.single().size)
    }

    @Test
    fun aThirdBallUpIsReportedToo() {
        assertEquals(3, feed(0..50) { listOf(left, right, third) }.values.single().size)
    }

    @Test
    fun aThirdBallTheDetectorKeepsMissingStillCounts() {
        val holds = feed(0..50) { i -> if (i % 4 == 0) listOf(left, right, third) else listOf(right, left) }
        assertEquals(3, holds.values.single().size)
    }

    @Test
    fun aThirdBallFoundAfterTheReportChangesNothing() {
        assertEquals(1, feed(0..30) { listOf(left, right) }.size)
        assertEquals(0, feed(31..100) { i -> if (i < 60) listOf(left, right, third) else listOf(left, right) }.size)
    }

    @Test
    fun aShortMissDoesNotStartTheHoldAgainAndALongOneDoes() {
        assertEquals(setOf(20), feed(0..30) { i -> if (i in 8..12) listOf(left) else listOf(left, right) }.keys)
        watch.reset()
        assertEquals(setOf(36), feed(0..40) { i -> if (i in 8..15) listOf(left) else listOf(left, right) }.keys)
    }

    @Test
    fun theNextHoldNeedsTheBallsToMoveOrGoDown() {
        assertEquals(1, feed(0..30) { listOf(left, right) }.size)
        val moved = ball(400.0, 100.0)
        assertEquals(HeldBall(400.0, 100.0), feed(31..60) { listOf(moved, right) }.values.single()[0])
        assertEquals(0, feed(61..70) { listOf(ball(400.0, 600.0), ball(800.0, 600.0)) }.size)
        assertEquals(1, feed(71..100) { listOf(moved, right) }.size)
    }

    @Test
    fun twoBallsInOneHandMarkNothing() {
        assertEquals(0, feed(0..50) { listOf(right, third) }.size)
    }

    @Test
    fun resetAndATimeThatJumpsBackStartTheHoldAgain() {
        feed(0..15) { listOf(left, right) }
        watch.reset()
        assertEquals(setOf(36), feed(16..40) { listOf(left, right) }.keys)
        assertNull(watch.onDetections(0.0, listOf(left, right), HEIGHT_PX))
        assertEquals(setOf(20), feed(1..30) { listOf(left, right) }.keys)
    }
}
