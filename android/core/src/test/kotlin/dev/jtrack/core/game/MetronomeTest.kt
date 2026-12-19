package dev.jtrack.core.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Port of `src/game/metronome.test.ts`. */
class MetronomeTest {
    private fun evenThrows(
        bpm: Double,
        n: Int,
        startSec: Double = 0.0,
    ): List<Double> = List(n) { startSec + (it * 60) / bpm }

    @Test
    fun clampBpmKeepsTheRangeAndRounds() {
        assertEquals(MIN_BPM, clampBpm(10.0), 0.0)
        assertEquals(MAX_BPM, clampBpm(999.0), 0.0)
        assertEquals(120.0, clampBpm(120.4), 0.0)
        assertEquals(DEFAULT_BPM, clampBpm(Double.NaN), 0.0)
    }

    @Test
    fun rollingTempoIsNullWithTooFewThrows() {
        assertNull(rollingTempo(evenThrows(120.0, 6)))
    }

    @Test
    fun rollingTempoReadsTheBpmOfEvenThrows() {
        val t = rollingTempo(evenThrows(150.0, 12))!!
        assertEquals(150.0, t.bpm, 1e-5)
        assertEquals(0.0, t.variation, 1e-5)
    }

    @Test
    fun mergesThrowsCloserThanABeat() {
        val times = evenThrows(120.0, 10).flatMap { listOf(it, it + 0.04) }
        assertEquals(120.0, rollingTempo(times)!!.bpm, 1e-5)
    }

    @Test
    fun isNullWhileAPauseIsInTheWindowAndRecoversAfter() {
        val times = evenThrows(120.0, 8) + listOf(20.0) + evenThrows(120.0, 8, 20.5)
        assertNull(rollingTempo(times.subList(0, 10)))
        assertEquals(120.0, rollingTempo(times)!!.bpm, 0.5)
    }

    @Test
    fun isOnTempoNearTheMetronomeEvenIfThePhaseIsArbitrary() {
        assertEquals(TempoClass.ON_TEMPO, classifyTempo(rollingTempo(evenThrows(122.0, 12, 0.337)), 120.0))
    }

    @Test
    fun isFastOrSlowALittleFurtherOut() {
        assertEquals(TempoClass.FAST, classifyTempo(rollingTempo(evenThrows(132.0, 12)), 120.0))
        assertEquals(TempoClass.SLOW, classifyTempo(rollingTempo(evenThrows(108.0, 12)), 120.0))
    }

    @Test
    fun isNeitherWhenFarOffOrUnknown() {
        assertNull(classifyTempo(rollingTempo(evenThrows(200.0, 12)), 120.0))
        assertNull(classifyTempo(null, 120.0))
    }

    @Test
    fun needsSteadyGapsForOnTempo() {
        // Right on average (120 BPM) but alternating 0.3 s and 0.7 s.
        val times = mutableListOf(0.0)
        for (i in 0 until 12) times.add(times[i] + (if (i % 2 == 0) 0.3 else 0.7))
        assertNull(classifyTempo(rollingTempo(times), 120.0))
    }

    @Test
    fun bpmFromApexesIsNullWithFewerThan4Apexes() {
        assertNull(bpmFromApexes(listOf(0.0, 0.5, 1.0)))
    }

    @Test
    fun takesTheMedianIntervalIgnoringAnOutlierAndJitter() {
        val bpm = bpmFromApexes(listOf(0.0, 0.51, 1.0, 1.49, 3.5, 4.0, 4.51))!!
        assertTrue(bpm in 119.0..121.0)
    }

    @Test
    fun halvesARateOverTheMaximum() {
        assertEquals(200.0, bpmFromApexes(evenThrows(400.0, 8))!!, 0.0)
    }

    @Test
    fun givesMoreBallsMoreRoomBeforeItHalves() {
        assertEquals(300.0, throwRateCeilingBpm(), 0.0)
        assertEquals(360.0, throwRateCeilingBpm(4), 0.0)
        assertEquals(420.0, throwRateCeilingBpm(5), 0.0)
        assertEquals(165.0, bpmFromApexes(evenThrows(330.0, 8), 3)!!, 0.0)
        assertEquals(330.0, bpmFromApexes(evenThrows(330.0, 8), 4)!!, 0.0)
        assertEquals(400.0, bpmFromApexes(evenThrows(400.0, 8), 5)!!, 0.0)
        assertEquals(250.0, bpmFromApexes(evenThrows(500.0, 8), 5)!!, 0.0)
    }

    @Test
    fun scoresARoundThrownAtTheMetronomeTempo() {
        val m = metronomeMetrics(evenThrows(120.0, 30), 120.0)
        assertEquals(120.0, m.averageBpm!!, 1e-5)
        assertEquals(0.0, m.errorPct!!, 1e-5)
        assertEquals(24, m.onTempo)
        assertEquals(24.0 / 30, m.onTempoShare!!, 1e-5)
    }

    @Test
    fun showsASlowRoundAsNegativeErrorAndSlowThrows() {
        val m = metronomeMetrics(evenThrows(108.0, 30), 120.0)
        assertEquals(-10.0, m.errorPct!!, 1e-5)
        assertEquals(24, m.slow)
        assertEquals(0, m.onTempo)
    }

    @Test
    fun handlesAnEmptyRound() {
        val m = metronomeMetrics(emptyList(), 120.0)
        assertNull(m.averageBpm)
        assertNull(m.onTempoShare)
        assertNull(m.variation)
    }

    @Test
    fun beatPulsePeaksAtTheTickEasesOutAndEnds() {
        assertEquals(1.0, beatPulse(0.0), 0.0)
        assertTrue(beatPulse(0.075) > 0)
        assertTrue(beatPulse(0.075) < beatPulse(0.02))
        assertEquals(0.0, beatPulse(0.15), 0.0)
        assertEquals(0.0, beatPulse(-0.01), 0.0)
        assertNotNull(beatPulse(0.05))
    }
}
