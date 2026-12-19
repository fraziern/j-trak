package dev.jtrack.core.game

import dev.jtrack.core.track.Peak
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

/** A hit result for tests: the same `result` helper `stats.test.ts` and others in `src/game` build by hand. */
fun hitResult(
    side: Side,
    hit: Boolean,
    score: Int,
    dyPx: Double = 0.0,
    peak: Peak = Peak(1, 1, 1.0, 0.0, 0.0, 1.01, 1.0, 20),
) = HitResult(peak, side, hit, score, 0.0, dyPx, abs(dyPx), 40.0, 40.0)

/** Port of `src/game/stats.test.ts`. */
class StatsTest {
    private fun run(results: List<HitResult>): SessionStats = results.fold(emptyStats()) { s, r -> addResult(s, r) }

    @Test
    fun startsEmptyWithNothingToAverage() {
        val s = summarize(emptyStats())
        assertEquals(0, s.scored)
        assertEquals(0, s.misses)
        assertNull(s.accuracy)
        assertNull(s.meanScore)
        assertEquals(0, s.totalScore)
        assertNull(s.heightStdPx)
        assertNull(s.heightBiasPx)
        assertEquals(SideSummary(0, 0, 0, null), s.left)
    }

    @Test
    fun countsHitsAndMissesAccuracyAndAMeanScoreWithMissesAs0() {
        val s =
            summarize(
                run(
                    listOf(
                        hitResult(Side.RIGHT, true, 100),
                        hitResult(Side.LEFT, true, 50),
                        hitResult(Side.RIGHT, false, 0),
                        hitResult(Side.LEFT, false, 0),
                    ),
                ),
            )
        assertEquals(4, s.scored)
        assertEquals(2, s.hits)
        assertEquals(2, s.misses)
        assertEquals(0.5, s.accuracy!!, 0.0)
        assertEquals(37.5, s.meanScore!!, 0.0)
    }

    @Test
    fun countsAHitThatScores0OnTheEdgeAsAHit() {
        val s = summarize(run(listOf(hitResult(Side.RIGHT, true, 0))))
        assertEquals(1, s.hits)
        assertEquals(0, s.misses)
        assertEquals(1.0, s.accuracy!!, 0.0)
        assertEquals(0.0, s.meanScore!!, 0.0)
        assertEquals(1, s.streak)
    }

    @Test
    fun tracksTheCurrentAndBestStreakAMissEndsTheRun() {
        val hit = hitResult(Side.LEFT, true, 80)
        var stats = run(listOf(hit, hit, hit))
        assertEquals(3, summarize(stats).streak)
        assertEquals(3, summarize(stats).bestStreak)
        stats = addResult(stats, hitResult(Side.LEFT, false, 0))
        assertEquals(0, summarize(stats).streak)
        assertEquals(3, summarize(stats).bestStreak)
        stats = addResult(addResult(stats, hit), hit)
        assertEquals(2, summarize(stats).streak)
        assertEquals(3, summarize(stats).bestStreak)
        stats = addResult(addResult(stats, hit), hit)
        assertEquals(4, summarize(stats).streak)
        assertEquals(4, summarize(stats).bestStreak)
    }

    @Test
    fun keepsAccuracyPerSideInVideoSpaceSides() {
        val s =
            summarize(
                run(
                    listOf(
                        hitResult(Side.LEFT, true, 90),
                        hitResult(Side.LEFT, true, 90),
                        hitResult(Side.LEFT, false, 0),
                        hitResult(Side.RIGHT, true, 90),
                    ),
                ),
            )
        assertEquals(SideSummary(3, 2, 180, 2.0 / 3), s.left)
        assertEquals(SideSummary(1, 1, 90, 1.0), s.right)
    }

    @Test
    fun computesTheSpreadAndTheBiasOfThePeakHeightOffset() {
        // dy: -10, 0, 10, 20 -> mean 5, sample standard deviation sqrt(500/3).
        val s = summarize(run(listOf(-10.0, 0.0, 10.0, 20.0).map { hitResult(Side.RIGHT, true, 50, it) }))
        assertEquals(5.0, s.heightBiasPx!!, 1e-9)
        assertEquals(sqrt(500.0 / 3), s.heightStdPx!!, 1e-9)
    }

    @Test
    fun hasNoSpreadFromOneThrowButAlreadyABias() {
        val s = summarize(run(listOf(hitResult(Side.RIGHT, true, 50, -7.0))))
        assertNull(s.heightStdPx)
        assertEquals(-7.0, s.heightBiasPx!!, 1e-9)
    }

    @Test
    fun staysAccurateOverALongSession() {
        val values = (0 until 5000).map { 1e6 + (it % 7) - 3 }
        val s = summarize(run(values.map { hitResult(Side.LEFT, true, 10, it) }))
        val mean = values.sum() / values.size
        val variance = values.sumOf { (it - mean) * (it - mean) } / (values.size - 1)
        assertEquals(sqrt(variance), s.heightStdPx!!, 1e-6)
    }

    @Test
    fun ignoresANonFiniteOffsetForTheSpreadButStillCountsTheThrow() {
        val s = summarize(run(listOf(hitResult(Side.LEFT, true, 50, Double.NaN), hitResult(Side.LEFT, true, 50, 4.0))))
        assertEquals(2, s.scored)
        assertEquals(4.0, s.heightBiasPx!!, 1e-9)
        assertNull(s.heightStdPx)
    }

    @Test
    fun doesNotChangeTheStatsItIsGiven() {
        val before = emptyStats()
        addResult(before, hitResult(Side.LEFT, true, 50, 3.0))
        assertEquals(emptyStats(), before)
    }

    @Test
    fun countsTheTempoClassAndLeavesThePointsAlone() {
        var s = addResult(emptyStats(), hitResult(Side.LEFT, true, 80), TempoClass.ON_TEMPO)
        s = addResult(s, hitResult(Side.RIGHT, false, 0), TempoClass.FAST)
        s = addResult(s, hitResult(Side.RIGHT, true, 70), TempoClass.SLOW)
        assertEquals(150, s.scoreSum)
        val sum = summarize(s)
        assertEquals(1, sum.onTempo)
        assertEquals(1, sum.fast)
        assertEquals(1, sum.slow)
    }

    @Test
    fun bonusPointsAddToTheTotalScoreOnlyNotTheMeanOrASide() {
        val s = addBonus(addResult(emptyStats(), hitResult(Side.LEFT, true, 80)), 100)
        val sum = summarize(s)
        assertEquals(180, sum.totalScore)
        assertEquals(80.0, sum.meanScore!!, 0.0)
        assertEquals(80, sum.left.score)
    }

    @Test
    fun readsAScoreModeFromItsSavedText() {
        assertEquals(ScoreMode.HITS, ScoreMode.fromCode("hits"))
        assertEquals(ScoreMode.POINTS, ScoreMode.fromCode("points"))
        assertNull(ScoreMode.fromCode("other"))
        assertNull(ScoreMode.fromCode(null))
    }
}
