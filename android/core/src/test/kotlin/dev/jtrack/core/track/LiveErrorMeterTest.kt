package dev.jtrack.core.track

import dev.jtrack.core.util.jsHypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Port of `src/track/liveError.test.ts`. */
class LiveErrorMeterTest {
    private fun ring(
        x: Double,
        y: Double,
    ) = RingPosition(x, y)

    @Test
    fun measuresTheDistanceFromTheRingDrawnAtAFrameToTheDetectorCenterOfThatFrame() {
        val m = LiveErrorMeter(20.0, LiveErrorOptions(rate = 1.0))
        m.record(1.0, listOf(ring(100.0, 100.0)))
        m.record(1.1, listOf(ring(500.0, 500.0)))
        m.compare(1.0, listOf(ring(103.0, 104.0)))
        assertEquals(5.0, m.meanPx, 1e-6)
        assertEquals(0.0, m.farFraction, 0.0)
    }

    @Test
    fun pairsEachCenterWithTheNearestRingAndCountsTheFarOnes() {
        val m = LiveErrorMeter(20.0, LiveErrorOptions(rate = 1.0))
        m.record(2.0, listOf(ring(0.0, 0.0), ring(300.0, 0.0)))
        m.compare(2.0, listOf(ring(310.0, 40.0))) // 41 px from the nearer ring
        assertEquals(jsHypot(10.0, 40.0), m.meanPx, 1e-6)
        assertEquals(1.0, m.farFraction, 0.0)
    }

    @Test
    fun skipsACenterNoRingIsNearAFrameItHasNoRecordOfAndAnEmptyFrame() {
        val m = LiveErrorMeter(20.0)
        m.record(3.0, listOf(ring(0.0, 0.0)))
        m.record(4.0, emptyList())
        m.compare(3.0, listOf(ring(900.0, 900.0))) // too far from every ring: another ball, no track
        m.compare(9.0, listOf(ring(0.0, 0.0)))
        m.compare(4.0, listOf(ring(0.0, 0.0)))
        assertTrue(m.meanPx.isNaN())
    }

    @Test
    fun forgetsOldFramesAndStartsOverOnReset() {
        val m = LiveErrorMeter(20.0, LiveErrorOptions(keepSec = 0.5, rate = 1.0))
        m.record(0.0, listOf(ring(0.0, 0.0)))
        m.record(1.0, listOf(ring(0.0, 0.0)))
        m.compare(0.0, listOf(ring(5.0, 0.0)))
        assertTrue(m.meanPx.isNaN()) // frame 0 is gone
        m.compare(1.0, listOf(ring(5.0, 0.0)))
        assertEquals(5.0, m.meanPx, 1e-6)
        m.reset()
        assertTrue(m.meanPx.isNaN())
    }

    @Test
    fun averagesWithTheGivenRate() {
        val m = LiveErrorMeter(20.0, LiveErrorOptions(rate = 0.5))
        m.record(1.0, listOf(ring(0.0, 0.0)))
        m.compare(1.0, listOf(ring(10.0, 0.0)))
        m.compare(1.0, listOf(ring(20.0, 0.0)))
        assertEquals(15.0, m.meanPx, 1e-6)
    }
}
