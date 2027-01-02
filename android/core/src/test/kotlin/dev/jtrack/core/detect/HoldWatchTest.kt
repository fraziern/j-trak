package dev.jtrack.core.detect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.max
import kotlin.math.pow
import kotlin.random.Random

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
    fun twoBallsInOneHandSeenOneAtATimeCountAsTwo() {
        val holds = feed(0..50) { i -> if (i % 2 == 0) listOf(left, right) else listOf(left, third) }
        assertEquals(3, holds.values.single().size)
    }

    @Test
    fun aBallSeenElsewhereForOneFrameDoesNotRepeatTheReport() {
        assertEquals(setOf(20), feed(0..100) { i -> if (i == 31) listOf(left, third) else listOf(left, right) }.keys)
    }

    @Test
    fun aBallOfThreeThatMovesMakesANewHold() {
        assertEquals(1, feed(0..30) { listOf(left, right, third) }.size)
        assertEquals(0, feed(31..40) { listOf(right, third) }.size) // blurred on its way
        val moved = feed(41..80) { listOf(ball(400.0, 100.0), right, third) }.values.single()
        assertEquals(HeldBall(400.0, 100.0), moved[0])
    }

    @Test
    fun loweringOneOfThreeBallsPlacesNothing() {
        assertEquals(1, feed(0..30) { listOf(left, right, third) }.size)
        assertEquals(0, feed(31..100) { listOf(left, right) }.size)
    }

    @Test
    fun falseBoxesDoNotStartTheHoldAgain() {
        val falseBox = ball(600.0, 100.0)
        val holds = feed(0..100) { i -> listOf(left, right) + if (i % 20 == 18) listOf(falseBox) else emptyList() }
        assertEquals(setOf(25), holds.keys) // once the false box of 18 is forgotten
        assertEquals(2, holds.values.single().size)
    }

    @Test
    fun aBoxThatIsHardlyEverThereDoesNotBlockTheHold() {
        val rare = ball(600.0, 100.0)
        val holds = feed(0..100) { i -> listOf(left, right) + if (i % 6 == 0) listOf(rare) else emptyList() }
        assertEquals(2, holds.values.single().size)
    }

    @Test
    fun aBallThatIsMissedAndFoundAgainDoesNotRepeatTheReport() {
        val holds = feed(0..120) { i -> if (i in 31..40) listOf(left, right) else listOf(left, right, third) }
        assertEquals(setOf(20), holds.keys)
    }

    @Test
    fun oneHandGoingDownAfterAnotherBallCameUpPlacesNothing() {
        val late = ball(600.0, 150.0)
        val holds =
            feed(0..140) { i ->
                when {
                    i < 31 -> listOf(left, right)
                    i < 60 -> listOf(left, right, late)
                    else -> listOf(right, late)
                }
            }
        assertEquals(setOf(20), holds.keys)
    }

    @Test
    fun shakyHandsStillHold() {
        val random = Random(1)
        val holds =
            feed(0..60) {
                listOf(400.0 to 200.0, 800.0 to 220.0).map { (x, y) ->
                    ball(x + random.nextDouble(-10.0, 10.0), y + random.nextDouble(-10.0, 10.0))
                }
            }
        assertEquals(1, holds.size)
    }

    /** One pattern: [balls] in a cascade, each [flightSec] in the air, peaking [peakPx] above the middle. */
    private fun juggleHolds(
        balls: Int,
        rate: Int,
        flightSec: Double,
        peakPx: Double,
        handsPx: Double,
    ): Int {
        val gPxPerS2 = 5600.0
        val beatSec = (flightSec + 0.25) / balls
        val watch = HoldWatch()
        return (0 until 15 * rate).count { i ->
            val t = i.toDouble() / rate
            val last = (t / beatSec).toInt()
            val up =
                (max(0, last - 2 * balls)..last).mapNotNull { k ->
                    val s = t - k * beatSec
                    val side = if (k % 2 == 0) -1 else 1
                    val x = 640 + side * handsPx * (0.35 - s / flightSec)
                    val y = HEIGHT_PX / 2 - peakPx + gPxPerS2 * (s - flightSec / 2).pow(2) / 2
                    if (s <= flightSec) ball(x, y) else null
                }
            watch.onDetections(t, up, HEIGHT_PX) != null
        }
    }

    @Test
    fun jugglingIsNotAHold() {
        for (balls in 3..5) {
            for (rate in listOf(13, 20, 30)) {
                for (flight in listOf(0.5, 0.6, 0.75, 0.9, 1.1)) {
                    for (peakPx in listOf(40.0, 120.0, 240.0)) {
                        for (handsPx in listOf(80.0, 200.0, 320.0)) {
                            val holds = juggleHolds(balls, rate, flight, peakPx, handsPx)
                            assertEquals("$balls balls, $rate/s, $flight s, $peakPx px, $handsPx px", 0, holds)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun aSlowDriftIsOneHoldUntilItLeavesTheBallsWidth() {
        val holds = feed(0..60) { i -> listOf(ball(400.0 + i / 2.0, 200.0), right) }
        assertEquals(setOf(20), holds.keys)
        assertEquals(0, feed(61..100) { listOf(ball(430.0, 200.0), right) }.size)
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
