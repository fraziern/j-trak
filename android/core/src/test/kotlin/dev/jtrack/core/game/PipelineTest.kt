package dev.jtrack.core.game

import dev.jtrack.core.synth.CascadeOptions
import dev.jtrack.core.synth.ObserveOptions
import dev.jtrack.core.synth.PatternKind
import dev.jtrack.core.synth.SynthFrame
import dev.jtrack.core.synth.generateCascade
import dev.jtrack.core.synth.observe
import dev.jtrack.core.track.PeakDetector
import dev.jtrack.core.track.TrackManager
import dev.jtrack.core.track.peakOptionsForFrame
import dev.jtrack.core.track.trackerOptionsForFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import dev.jtrack.core.synth.Peak as ExactPeak
import dev.jtrack.core.track.Peak as FoundPeak

/**
 * Port of `src/game/pipeline.test.ts`: the whole scoring path on a synthetic cascade (tracker, peak detector, hit
 * evaluator, feedback log). The targets are put where the exact apexes are, so a correct pipeline hits nearly every
 * throw, and feedback must start within the 100 ms budget of the apex.
 */
class PipelineTest {
    private class Scored(
        val peak: FoundPeak,
        val hit: Boolean,
        val score: Int,
        val side: Side,
    )

    private class Run(
        val results: List<Scored>,
        val exact: List<ExactPeak>,
        val stats: SessionStats,
        val log: FeedbackLog,
    )

    private fun inRound(t: Double) = t > 2 && t < 19

    private fun run(
        noiseSigmaPx: Double,
        dropProb: Double,
        seed: Int,
        side: Side = Side.LEFT,
    ): Run {
        val cascade = generateCascade(CascadeOptions(durationSec = 20.0, fps = 60.0))
        val exact = cascade.peaks.filter { inRound(it.tSec) }
        // This cascade throws straight up, so every apex is at one x. The center line is 60 px to one side of it, with
        // the targets 60 px either side, so the apexes belong to the target on the other side of the line.
        val apexXPx = exact.first().xPx
        val yPx = exact.fold(0.0) { sum, p -> sum + p.yPx } / exact.size
        val radiusPx = 25.0
        val targets =
            if (side == Side.LEFT) {
                TargetPair(Circle(apexXPx, yPx, radiusPx), Circle(apexXPx + 120, yPx, radiusPx))
            } else {
                TargetPair(Circle(apexXPx - 120, yPx, radiusPx), Circle(apexXPx, yPx, radiusPx))
            }
        val dets =
            observe(cascade.frames, ObserveOptions(noiseSigmaPx = noiseSigmaPx, dropProb = dropProb, seed = seed))
        val mgr = TrackManager()
        val detector = PeakDetector()
        val log = FeedbackLog()
        val results = ArrayList<Scored>()
        var stats = emptyStats()
        cascade.frames.forEachIndexed { i, frame ->
            mgr.advance(frame.tSec)
            mgr.ingest(frame.tSec, dets[i])
            for (peak in detector.update(frame.tSec, mgr.tracks, mgr.gravityPxPerS2)) {
                val r = evaluatePeak(peak, targets) ?: continue
                log.add(r)
                if (inRound(peak.tSec)) stats = addResult(stats, r)
                results.add(Scored(peak, r.hit, r.score, r.side))
            }
        }
        return Run(results.filter { inRound(it.peak.tSec) }, exact, stats, log)
    }

    @Test
    fun `scores every throw once, mostly hits, each detected within 100 ms of its apex`() {
        val (results, exact) = run(0.0, 0.0, 1).let { it.results to it.exact }
        assertEquals(exact.size, results.size)
        val hits = results.filter { it.hit }
        assertTrue(hits.size.toDouble() / results.size > 0.95)
        assertTrue(hits.minOf { it.score } > 60)
        for (r in results) assertTrue(r.peak.detectedSec - r.peak.tSec < 0.1)
    }

    @Test
    fun `keeps scoring with detector noise and dropped detections`() {
        for (seed in listOf(1, 2, 3)) {
            val r = run(2.0, 0.3, seed)
            assertTrue(r.results.size >= r.exact.size - 1)
            assertTrue(r.results.size <= r.exact.size + 1) // no doubles
            assertTrue(r.results.count { it.hit }.toDouble() / r.results.size > 0.8)
            for (s in r.results) assertTrue(s.peak.detectedSec - s.peak.tSec < 0.1)
        }
    }

    @Test
    fun `feeds the session stats with every scored throw counted on the side it was on`() {
        val r = run(0.0, 0.0, 1)
        val s = summarize(r.stats)
        assertEquals(r.results.size, s.scored)
        assertEquals(r.results.count { it.hit }, s.hits)
        assertEquals(r.results.size, s.left.scored + s.right.scored)
        assertTrue(s.bestStreak > 0)
    }

    @Test
    fun `attributes each peak to the side of the center line it is on`() {
        for (side in listOf(Side.LEFT, Side.RIGHT)) {
            val r = run(0.0, 0.0, 1, side)
            assertTrue(r.results.size > 50)
            assertTrue(r.results.all { it.side == side && it.hit })
        }
    }

    @Test
    fun `shows each result on the frame it was detected on then fades it out`() {
        val r = run(0.0, 0.0, 1)
        val last = r.results.last()
        assertTrue(r.log.active(last.peak.detectedSec).any { it.entry.atSec == last.peak.detectedSec })
        assertEquals(0, r.log.active(last.peak.detectedSec + 5).size)
    }

    /**
     * The same path for 4 balls (SPEC 7.2): a fountain and a sync pattern put their apexes over the two hands, one
     * target each side of the center line, so both sides are scored.
     */
    private fun fourBalls(pattern: PatternKind) {
        val pat = generateCascade(CascadeOptions(balls = 4, pattern = pattern, durationSec = 20.0, fps = 60.0))
        val centerXPx = CascadeOptions().centerXPx
        val exact = pat.peaks.filter { inRound(it.tSec) }
        val left = exact.first { it.xPx < centerXPx }
        val right = exact.first { it.xPx > centerXPx }
        val targets = TargetPair(Circle(left.xPx, left.yPx, 25.0), Circle(right.xPx, right.yPx, 25.0))
        val dets = observe(pat.frames, ObserveOptions(noiseSigmaPx = 2.0, seed = 1))
        val mgr = TrackManager(trackerOptionsForFrame(720.0))
        val detector = PeakDetector(peakOptionsForFrame(720.0))
        var stats = emptyStats()
        val lagsSec = ArrayList<Double>()
        pat.frames.forEachIndexed { i: Int, frame: SynthFrame ->
            mgr.advance(frame.tSec)
            mgr.ingest(frame.tSec, dets[i])
            for (peak in detector.update(frame.tSec, mgr.tracks, mgr.gravityPxPerS2)) {
                val r = evaluatePeak(peak, targets)
                if (r == null || !inRound(peak.tSec)) continue
                stats = addResult(stats, r)
                lagsSec.add(peak.detectedSec - peak.tSec)
            }
        }
        val s = summarize(stats)
        assertEquals(exact.size, s.scored)
        assertTrue(s.hits.toDouble() / s.scored > 0.95)
        assertTrue(s.left.scored > 0.4 * exact.size)
        assertTrue(s.right.scored > 0.4 * exact.size)
        assertEquals(s.scored, s.left.scored + s.right.scored)
        for (lag in lagsSec) assertTrue(lag < 0.1)
    }

    @Test
    fun `a 4-ball fountain scores every throw once, mostly hits, on both sides`() = fourBalls(PatternKind.FOUNTAIN)

    @Test
    fun `a 4-ball sync scores every throw once, mostly hits, on both sides`() = fourBalls(PatternKind.SYNC)
}
