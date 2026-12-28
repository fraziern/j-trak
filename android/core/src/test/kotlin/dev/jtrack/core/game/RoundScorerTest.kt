package dev.jtrack.core.game

import dev.jtrack.core.track.Peak
import dev.jtrack.core.track.TrackLogMeta
import dev.jtrack.core.track.TrackLogWriter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Translated from `src/game/roundScorer.test.ts`. */
class RoundScorerTest {
    private val pair = TargetPair(Circle(400.0, 300.0, 50.0), Circle(800.0, 300.0, 50.0))

    private fun setup(
        radiusScale: Double = 1.0,
        bpm: Double? = null,
    ) = ScoringSetup(pair, radiusScale, bpm, emptyList(), 3000.0)

    private fun peakAt(
        xPx: Double,
        yPx: Double,
        tSec: Double = 0.0,
    ) = Peak(1, 0, tSec, xPx, yPx, tSec + 0.05, 0.0, 5)

    private class Started(
        val scorer: RoundScorer,
        val log: TrackLogWriter,
    ) {
        fun logged(): List<JsonObject> {
            val text = log.toJson(TrackLogMeta("", 0, 0, "test", "m", 1, "cpu"))
            val records = (Json.parseToJsonElement(text) as JsonObject)["records"] as JsonArray
            return records.map { it as JsonObject }
        }
    }

    private fun start(autoCorrect: Boolean = false): Started {
        val log = TrackLogWriter()
        val scorer = RoundScorer(log)
        scorer.begin(autoCorrect)
        scorer.frame(0.0, false)
        return Started(scorer, log)
    }

    private fun str(
        o: JsonObject,
        key: String,
    ) = (o[key] as? JsonPrimitive)?.content

    @Test
    fun `judges a throw between rounds without counting it`() {
        val s = start()
        val sc = s.scorer
        assertEquals(100, sc.judge(peakAt(400.0, 300.0), pair)?.score)
        assertEquals(false, sc.judge(peakAt(500.0, 300.0), pair)?.hit)
        assertNull(sc.judge(peakAt(400.0, 500.0), pair))
        assertEquals(0, sc.summary.scored)
        assertEquals(0, sc.summary.totalScore)
        assertEquals(0, sc.summary.streak)
        assertTrue(sc.throws.isEmpty())
        assertTrue(sc.arcs.counted().isEmpty())
        assertEquals(PeakCounts(1, 1, 1, 0), sc.peakCounts)
        assertEquals(listOf("hit", "miss", "low"), s.logged().map { str(it, "res") })
    }

    @Test
    fun `counts hits, misses, low passes and the peaks that are not scored`() {
        val s = start()
        val sc = s.scorer
        assertEquals(100, sc.score(peakAt(400.0, 300.0), setup())?.result?.score)
        assertEquals(false, sc.score(peakAt(500.0, 300.0), setup())?.result?.hit)
        assertNull(sc.score(peakAt(400.0, 500.0), setup()))
        sc.skip(peakAt(400.0, 300.0))
        assertEquals(PeakCounts(1, 1, 1, 1), sc.peakCounts)
        assertEquals(2, sc.summary.scored)
        assertEquals(1, sc.summary.hits)
        assertEquals(100, sc.summary.totalScore)
        assertEquals(listOf(true, false), sc.throws.map { it.hit })
        assertEquals(listOf("hit", "miss", "low", "off"), s.logged().map { str(it, "res") })
        sc.reset()
        assertEquals(0, sc.summary.scored)
        assertEquals(emptyList<RoundThrow>(), sc.throws)
        assertEquals(1, sc.peakCounts.hit)
        sc.resetPeakCounts()
        assertEquals(PeakCounts(0, 0, 0, 0), sc.peakCounts)
    }

    @Test
    fun `judges against the shrunken targets of a sniper round`() {
        val sc = start().scorer
        assertEquals(true, sc.score(peakAt(440.0, 300.0), setup())?.result?.hit)
        assertEquals(false, sc.score(peakAt(440.0, 300.0), setup(radiusScale = 0.5))?.result?.hit)
    }

    @Test
    fun `classes the throw rate with the metronome and adds the bonus for staying on it`() {
        val sc = start().scorer
        val bpm = 180.0
        val scored = (0 until 20).map { sc.score(peakAt(400.0, 300.0, it * 60 / bpm), setup(bpm = bpm)) }
        assertNull(scored[0]?.tempo)
        assertEquals(TempoClass.ON_TEMPO, scored.last()?.tempo)
        assertTrue(scored.flatMap { s -> s?.popups.orEmpty() }.any { it.kind == ArcadeKind.GROOVE })
        assertEquals(20 * 100 + 100, sc.summary.totalScore)
        val lastSec = 19 * 60 / bpm
        assertFalse(sc.tempoLost(lastSec + DROP_SEC - 0.1))
        assertTrue(sc.tempoLost(lastSec + DROP_SEC + 0.01))
        assertNull(sc.score(peakAt(400.0, 300.0, lastSec + 0.3), setup())?.tempo)
    }

    @Test
    fun `the round score uses the corrected targets and forgets the round on reset`() {
        val sc = start(autoCorrect = true).scorer
        throwOffCenter(sc)
        val before = sc.roundScore(3.0, null)
        assertEquals(100, before?.score)
        val editor =
            object : ShiftableTargets {
                override val circles = pair

                override fun shift(
                    dxPx: Double,
                    dyPx: Double,
                ) = Shifted(dxPx, dyPx)
            }
        assertTrue(sc.autoCorrect(WINDOW_SEC + 1, editor) != null)
        assertEquals(before, sc.roundScore(3.0, null))
        sc.reset()
        assertNull(sc.roundScore(3.0, null))
    }

    /** Throws 45 px right of both targets for longer than the correction waits, a frame each. */
    private fun throwOffCenter(scorer: RoundScorer): Double {
        var tSec = 0.0
        var i = 0
        while (tSec < WINDOW_SEC + 1) {
            tSec = i * 0.5
            scorer.frame(tSec, false)
            scorer.score(peakAt(if (i % 2 == 0) 445.0 else 845.0, 300.0, tSec), setup())
            i++
        }
        return tSec
    }

    private class FakeTargets(
        val pair: TargetPair,
        val shifts: MutableList<Pair<Double, Double>>,
    ) : ShiftableTargets {
        override val circles: TargetPair = pair

        override fun shift(
            dxPx: Double,
            dyPx: Double,
        ): Shifted {
            shifts.add(dxPx to dyPx)
            return Shifted(dxPx, dyPx)
        }
    }

    @Test
    fun `moves the targets to the throws once and scores those throws again`() {
        val s = start(autoCorrect = true)
        val sc = s.scorer
        val nowSec = throwOffCenter(sc)
        assertTrue(abs(sc.summary.meanScore!! - 10) < 1e-6)
        val shifts = ArrayList<Pair<Double, Double>>()
        assertEquals(Shift(45.0, 0.0), sc.autoCorrect(nowSec, FakeTargets(pair, shifts)))
        assertEquals(100.0, sc.summary.meanScore!!, 0.0)
        assertTrue(sc.throws.all { it.score == 100 })
        assertEquals(sc.throws.size, sc.peakCounts.hit)
        val records = s.logged()
        assertTrue(records.filter { str(it, "k") == "p" }.all { (it["d"] as JsonPrimitive).content.toDouble() == 0.0 })
        assertEquals("targets auto-corrected by 45, 0 px", str(records.last(), "what"))
        assertNull(sc.autoCorrect(nowSec + 10, FakeTargets(pair, shifts)))
        assertEquals(1, shifts.size)
    }

    @Test
    fun `leaves the targets alone when switched off or stopped by hand`() {
        val shifts = ArrayList<Pair<Double, Double>>()
        val off = start(false).scorer
        assertNull(off.autoCorrect(throwOffCenter(off), FakeTargets(pair, shifts)))
        val stopped = start(true).scorer
        val nowSec = throwOffCenter(stopped)
        stopped.stopAutoCorrect()
        assertNull(stopped.autoCorrect(nowSec, FakeTargets(pair, shifts)))
        assertEquals(0, shifts.size)
    }
}
