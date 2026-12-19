package dev.jtrack.core.track

import dev.jtrack.core.detect.Detection
import dev.jtrack.core.synth.CascadeOptions
import dev.jtrack.core.synth.ObserveOptions
import dev.jtrack.core.synth.PatternKind
import dev.jtrack.core.synth.SiteswapOptions
import dev.jtrack.core.synth.SynthFrame
import dev.jtrack.core.synth.generateCascade
import dev.jtrack.core.synth.generateSiteswap
import dev.jtrack.core.synth.observe
import dev.jtrack.core.util.jsHypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import dev.jtrack.core.synth.Peak as ExactPeak

/**
 * Port of `src/track/multiBall.test.ts`: the tracker and peak detector on 4- and 5-ball patterns, with the app's
 * options on a 720 px high frame. `plain` balls come with no color (every box class `unknown`): identity from motion
 * alone, as for the unlit plain balls.
 */
class MultiBallTest {
    private class Pattern(
        val frames: List<SynthFrame>,
        val peaks: List<ExactPeak>,
    )

    private class Case(
        val name: String,
        val balls: Int,
        /** Balls that may be followed by more than one ID in a run (a lost and re-born track). */
        val maxBallsWithManyIds: Int,
        val make: (durationSec: Double) -> Pattern,
    )

    private fun fixed(
        pattern: PatternKind,
        balls: Int,
    ): (Double) -> Pattern =
        { durationSec ->
            val options = CascadeOptions(balls = balls, pattern = pattern, durationSec = durationSec, fps = 60.0)
            val c = generateCascade(options)
            Pattern(c.frames, c.peaks)
        }

    private fun siteswap(throws: List<Int>): (Double) -> Pattern =
        { durationSec ->
            val p = generateSiteswap(SiteswapOptions(throws = throws, durationSec = durationSec, fps = 60.0))
            Pattern(p.frames, p.peaks)
        }

    private val fountain4 = Case("4-ball fountain", 4, 0, fixed(PatternKind.FOUNTAIN, 4))
    private val sync4 = Case("4-ball sync", 4, 0, fixed(PatternKind.SYNC, 4))
    private val cascade5 = Case("5-ball cascade", 5, 1, fixed(PatternKind.CASCADE, 5))

    private val cases =
        listOf(
            fountain4,
            sync4,
            cascade5,
            // The 4-ball drill for 5 balls: two crossing 5s and a held 2, so balls cross in mid-air.
            Case("4-ball 552", 4, 1, siteswap(listOf(5, 5, 2))),
            // Crossing 5s and 3s with a straight-up 4. (5 5 5 5 0 re-births a ball in about half the seeds at 30%
            // drops, up to 7 IDs: a known weak spot.)
            Case("4-ball 534", 4, 1, siteswap(listOf(5, 3, 4))),
        )

    private class RunResult(
        /** Share of frames (after warm-up) with exactly `balls` confirmed tracks. */
        val fullShare: Double,
        /** IDs given out in the run. */
        val issued: Int,
        /** Balls that were followed by more than one ID (while apart from the others). */
        val ballsWithManyIds: Int,
        val exactPeaks: Int,
        val missed: Int,
        /** Peaks reported that no throw explains. */
        val stray: Int,
        val maxErrPx: Double,
        /** Mean ms per frame of tracking plus peak detection. */
        val msPerFrame: Double,
    )

    private fun run(
        c: Case,
        plain: Boolean,
        dropProb: Double,
        seed: Int,
        durationSec: Double = 30.0,
    ): RunResult {
        val pat = c.make(durationSec)
        val dets: List<List<Detection>> =
            observe(
                pat.frames,
                ObserveOptions(noiseSigmaPx = 2.0, dropProb = dropProb, seed = seed, plainBalls = plain),
            )
        val mgr = TrackManager(trackerOptionsForFrame(720.0))
        val detector = PeakDetector(peakOptionsForFrame(720.0))
        val found = mutableListOf<Peak>()
        var full = 0
        var counted = 0
        var issued = 0
        var nanos = 0L
        val idsOfBall = HashMap<Int, MutableSet<Int>>()
        val warmupFrames = 180 // 3 s: births, the first catches and gravity settle here
        pat.frames.forEachIndexed { i, frame ->
            val t0 = System.nanoTime()
            mgr.advance(frame.tSec)
            mgr.ingest(frame.tSec, dets[i])
            found.addAll(detector.update(frame.tSec, mgr.tracks, mgr.gravityPxPerS2))
            nanos += System.nanoTime() - t0
            issued = maxOf(issued, mgr.tracks.maxOfOrNull { it.id } ?: issued)
            if (i < warmupFrames) return@forEachIndexed
            counted++
            val confirmed = mgr.tracks.filter { it.status != TrackStatus.TENTATIVE }
            if (confirmed.size == c.balls) full++
            // Which track follows each ball, judged where it is clear of the others: two balls that share a hand's
            // column pass through one point, and a swap there shows as a ball with two IDs.
            for (ball in frame.balls) {
                val apart =
                    frame.balls.all { o -> o.id == ball.id || jsHypot(o.xPx - ball.xPx, o.yPx - ball.yPx) > 20 }
                if (!apart) continue
                var bestId = -1
                var bestD = Double.POSITIVE_INFINITY
                for (t in confirmed) {
                    val d = jsHypot(t.xPx - ball.xPx, t.yPx - ball.yPx)
                    if (d < 25 && (bestId < 0 || d < bestD)) {
                        bestId = t.id
                        bestD = d
                    }
                }
                if (bestId < 0) continue
                idsOfBall.getOrPut(ball.id) { mutableSetOf() }.add(bestId)
            }
        }
        // Each throw gets its own reported peak: within 0.15 s and 100 px of it, the nearest one not taken yet. Two
        // apexes can be at once and in one place (sync; in 534 the 5 and the 3 that follows both peak over the center
        // at the same moment), so time or x alone pair the wrong two.
        val exact = pat.peaks.filter { it.tSec > 3 && it.tSec < durationSec - 1 }

        fun explains(
            f: Peak,
            e: ExactPeak,
        ) = Math.abs(f.tSec - e.tSec) <= 0.15 && Math.abs(f.xPx - e.xPx) < 100

        val taken = HashSet<Peak>()
        var missed = 0
        var maxErrPx = 0.0
        for (e in exact) {
            fun errPx(f: Peak) = jsHypot(f.xPx - e.xPx, f.yPx - e.yPx)
            val best = found.filter { it !in taken && explains(it, e) }.sortedBy { errPx(it) }.firstOrNull()
            if (best == null) {
                missed++
                continue
            }
            taken.add(best)
            maxErrPx = maxOf(maxErrPx, errPx(best))
        }
        val stray = found.count { f -> f.tSec > 3 && f.tSec < durationSec - 1 && exact.none { explains(f, it) } }
        return RunResult(
            full.toDouble() / counted,
            issued,
            idsOfBall.values.count { it.size > 1 },
            exact.size,
            missed,
            stray,
            maxErrPx,
            nanos / 1e6 / pat.frames.size,
        )
    }

    @Test
    fun keepsEveryBallTrackedWith30PercentDroppedDetections() {
        for (c in cases) {
            for (plain in listOf(false, true)) {
                for (seed in 1..3) {
                    val r = run(c, plain, 0.3, seed)
                    val what = "${c.name} plain=$plain seed=$seed"
                    assertTrue("$what fullShare ${r.fullShare}", r.fullShare > 0.99)
                    // At most one ball is re-born under a new ID in 30 s.
                    assertTrue("$what issued ${r.issued}", r.issued <= c.balls + 1)
                    // No swaps between balls, also for the ones that cross: in a 4-ball fountain the two balls of a
                    // hand pass through the same point in opposite directions, with no color to tell them apart.
                    assertTrue("$what many ${r.ballsWithManyIds}", r.ballsWithManyIds <= c.maxBallsWithManyIds)
                }
            }
        }
    }

    @Test
    fun reportsEveryApexWithin6PxWithNoStrayPeaksAndNoDrops() {
        for (c in cases) {
            for (plain in listOf(false, true)) {
                for (seed in 1..2) {
                    val r = run(c, plain, 0.0, seed, 20.0)
                    val what = "${c.name} plain=$plain seed=$seed"
                    assertTrue("$what peaks ${r.exactPeaks}", r.exactPeaks > 30)
                    assertTrue("$what missed ${r.missed}/${r.exactPeaks}", r.missed.toDouble() / r.exactPeaks < 0.02)
                    assertEquals("$what stray", 0, r.stray)
                    assertTrue("$what maxErr ${r.maxErrPx}", r.maxErrPx < 6)
                }
            }
        }
    }

    @Test
    fun findsEveryApexOfTheFiveBallCascadeWith30PercentDroppedDetections() {
        for (seed in 1..3) {
            val r = run(cascade5, false, 0.3, seed)
            assertTrue("missed ${r.missed}/${r.exactPeaks}", r.missed.toDouble() / r.exactPeaks < 0.05)
            assertTrue("stray ${r.stray}", r.stray <= 2)
            assertTrue("maxErr ${r.maxErrPx}", r.maxErrPx < 10)
        }
    }

    // A ball thrown straight up is slow for a stretch around its apex (under heldSpeedPxPerS for about 0.12 s at this
    // gravity). The tracker used to send a track dormant there as if held after one missed detection, and the apex was
    // never reported. A ball that was rising fast a moment ago is at the top of its throw, not at rest.
    @Test
    fun findsEveryApexOfStraightUpThrowsWithDroppedDetections() {
        for (c in listOf(fountain4, sync4)) {
            for (seed in 1..3) {
                val r = run(c, false, 0.3, seed)
                assertTrue("${c.name} missed ${r.missed}/${r.exactPeaks}", r.missed.toDouble() / r.exactPeaks < 0.03)
                assertTrue("${c.name} stray ${r.stray}", r.stray <= 1)
                assertTrue("${c.name} maxErr ${r.maxErrPx}", r.maxErrPx < 10)
            }
        }
    }

    @Test
    fun trackingAndPeakDetectionTakeWellUnder3MsAFrameForFiveBalls() {
        val r = run(cascade5, false, 0.3, 1)
        assertTrue("ms/frame ${r.msPerFrame}", r.msPerFrame < 3)
    }
}
