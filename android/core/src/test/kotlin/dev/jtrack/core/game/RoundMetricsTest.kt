package dev.jtrack.core.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

/** Translated from `src/game/roundMetrics.test.ts`. */
class RoundMetricsTest {
    private fun at(
        tSec: Double,
        segment: Int = 0,
        side: Side = Side.LEFT,
        hit: Boolean = true,
        score: Int = 50,
        upRadii: Double = 0.0,
    ) = RoundThrow(tSec, segment, side, hit, score, 0.0, 0.0, upRadii, 0.0)

    private fun near(
        expected: Double?,
        actual: Double?,
        tol: Double = 1e-5,
    ) {
        assertNotNull(actual)
        assertTrue("expected $expected, got $actual", abs(expected!! - actual!!) <= tol)
    }

    @Test
    fun `sampleSd is the sample SD and null under 2 values`() {
        near(sqrt(2.0), sampleSd(listOf(1.0, 3.0)))
        assertNull(sampleSd(listOf(1.0)))
    }

    @Test
    fun `spread is per side`() {
        val throws =
            listOf(
                at(1.0, upRadii = 1.0).copy(outRadii = 2.0),
                at(2.0, upRadii = 3.0).copy(outRadii = 2.0),
                at(3.0, side = Side.RIGHT, upRadii = 9.0),
            )
        assertEquals(Spread(sqrt(2.0), 0.0), sideSpread(throws, Side.LEFT))
        assertEquals(Spread(null, null), sideSpread(throws, Side.RIGHT))
    }

    @Test
    fun `firstAndLastThird splits by round time and ignores a bias that differs between the sides`() {
        val thirds =
            firstAndLastThird(
                listOf(
                    at(1.0, upRadii = 2.0, hit = false, score = 0),
                    at(2.0, upRadii = 2.0),
                    at(3.0, side = Side.RIGHT, upRadii = -2.0),
                    at(4.0, side = Side.RIGHT, upRadii = -2.0),
                    at(15.0),
                    at(29.0),
                ),
                30.0,
            )
        assertEquals(Portion(4, 0.75, 37.5, 0.0), thirds.first)
        assertEquals(Portion(1, 1.0, 50.0, null), thirds.last)
    }

    /** A peak every 0.5 s: 120 BPM. */
    private fun steady(
        from: Double,
        count: Int,
        segment: Int = 0,
    ) = List(count) { at(from + it * 0.5, segment = segment) }

    @Test
    fun `tempo counts a peak as a beat`() {
        val t = tempoOf(steady(0.0, 10))
        near(120.0, t.averageBpm)
        near(120.0, t.minBpm)
        near(120.0, t.maxBpm)
        assertEquals(4, t.series.size)
    }

    @Test
    fun `tempo leaves out a pause, a missed peak and the gap across a loop`() {
        val missed = steady(0.0, 16).filterIndexed { i, _ -> i != 8 }
        val t = tempoOf(missed + steady(30.0, 8) + steady(33.6, 8, 1))
        near(120.0, t.averageBpm)
        near(120.0, t.minBpm)
        assertTrue(
            t.series
                .map { it.run }
                .toSet()
                .size > 2,
        )
    }

    @Test
    fun `tempo never counts a drop even when the gaps are long enough to pass as one`() {
        val slow = listOf(0.0, 1.5, 3.0, 5.4, 6.9).map { at(it) }
        near(40.0, tempoOf(slow).averageBpm)
    }

    @Test
    fun `tempo treats a gap of exactly the drop length as a drop`() {
        assertNull(tempoOf(listOf(at(0.0), at(2.0))).averageBpm)
    }

    @Test
    fun `tempo counts balls thrown together as one beat`() {
        val pairs = steady(0.0, 10).flatMap { listOf(it, it.copy(tSec = it.tSec + 0.01)) }
        val t = tempoOf(pairs)
        near(120.0, t.averageBpm)
        near(120.0, t.maxBpm)
    }

    @Test
    fun `tempo shows only the average without a long enough run and nothing without a gap`() {
        val short = tempoOf(steady(0.0, 4))
        near(120.0, short.averageBpm)
        assertNull(short.minBpm)
        assertEquals(0, short.series.size)
        assertNull(tempoOf(listOf(at(1.0))).averageBpm)
        assertNull(tempoOf(emptyList()).averageBpm)
    }

    private fun record(
        points: Int,
        plannedSec: Double = 60.0,
        durationSec: Double = plannedSec,
    ) = RoundRecord(0, durationSec, plannedSec, points, 5, 10, 3)

    @Test
    fun `previousRounds averages the newest five of the same length`() {
        val history = listOf(1000, 100, 200, 300, 400, 500).map { record(it) } + record(9999, 30.0)
        assertEquals(PreviousRounds(5, 300.0, 0.5, 30.0, 3.0), previousRounds(history, 60.0, 60.0))
    }

    @Test
    fun `previousRounds leaves out earlier rounds ended early and the points of one cut short now`() {
        val history = listOf(record(100), record(5, durationSec = 5.0))
        val full = previousRounds(history, 60.0, 60.0)
        assertEquals(1, full?.rounds)
        assertEquals(100.0, full?.points)
        val cut = previousRounds(history, 60.0, 5.0)
        assertEquals(1, cut?.rounds)
        assertNull(cut?.points)
    }

    @Test
    fun `previousRounds does not compare the totals of untimed runs and is null with nothing alike`() {
        assertNull(previousRounds(listOf(record(100, 0.0)), 0.0, 40.0)?.points)
        assertNull(previousRounds(listOf(record(100)), 90.0, 90.0))
    }
}
