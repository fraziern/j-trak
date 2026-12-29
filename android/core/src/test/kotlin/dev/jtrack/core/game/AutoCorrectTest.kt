package dev.jtrack.core.game

import dev.jtrack.core.track.Peak
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Port of `src/game/autoCorrect.test.ts`. */
class AutoCorrectTest {
    private val pair = TargetPair(Circle(400.0, 300.0, 50.0), Circle(800.0, 300.0, 50.0))

    private fun peakAt(
        x: Double,
        y: Double,
    ) = Peak(1, 0, 0.0, x, y, 0.0, 0.0, 5)

    private fun runPeak(
        x: Double,
        y: Double,
        tSec: Double = 0.0,
    ): RunPeak {
        val peak = peakAt(x, y)
        return RunPeak(peak, pair, tSec, 0, evaluatePeak(peak, pair))
    }

    private fun results(vararg at: Pair<Double, Double>) = at.mapNotNull { (x, y) -> evaluatePeak(peakAt(x, y), pair) }

    @Test
    fun correctionShiftIsTheOffsetCommonToBothSides() {
        val shift = correctionShift(results(430.0 to 320.0, 430.0 to 320.0, 830.0 to 320.0, 830.0 to 320.0))
        assertEquals(Shift(30.0, 20.0), shift)
    }

    @Test
    fun leavesTheCenterAloneWhenTheThrowsAreOnlyNarrowerThanTheTargets() {
        val shift = correctionShift(results(420.0 to 300.0, 420.0 to 300.0, 780.0 to 300.0, 780.0 to 300.0))
        assertEquals(Shift(0.0, 0.0), shift)
    }

    @Test
    fun weighsTheSidesEquallyAndIgnoresAStrayThrow() {
        val shift =
            correctionShift(
                results(
                    400.0 to 310.0,
                    400.0 to 310.0,
                    400.0 to 310.0,
                    400.0 to 310.0,
                    400.0 to 100.0,
                    800.0 to 330.0,
                ),
            )
        assertEquals(Shift(0.0, 20.0), shift)
    }

    @Test
    fun needsEnoughThrowsOnBothSides() {
        assertNull(correctionShift(results(400.0 to 300.0, 800.0 to 300.0, 800.0 to 300.0)))
        assertNull(correctionShift(results(800.0 to 300.0, 800.0 to 300.0, 800.0 to 300.0, 800.0 to 300.0)))
    }

    /** [n] throws in turn at each of the x positions, all left of the center line (600). */
    private fun thrown(
        n: Int,
        vararg xs: Double,
    ) = List(n) { runPeak(xs[it % xs.size], 320.0) }

    @Test
    fun oneSidedShiftCentersTheTargetsOnAPatternThatIsAllOnOneSide() {
        assertEquals(Shift(-200.0, 20.0), oneSidedShift(thrown(8, 300.0, 500.0)))
        assertEquals(Shift(200.0, 20.0), oneSidedShift(thrown(8, 700.0, 900.0)))
    }

    @Test
    fun oneSidedShiftNeedsMoreThrowsAndLeavesThrowsOnBothSidesToCorrectionShift() {
        assertNull(oneSidedShift(thrown(7, 300.0, 500.0)))
        assertNull(oneSidedShift(thrown(8, 400.0, 800.0)))
        assertNull(oneSidedShift(emptyList()))
    }

    @Test
    fun oneSidedShiftDoesNotMoveForOneColumnOfThrowsWithOrWithoutAStray() {
        assertNull(oneSidedShift(thrown(12, 465.0, 485.0)))
        assertNull(oneSidedShift(thrown(9, 470.0) + runPeak(590.0, 320.0)))
    }

    @Test
    fun oneSidedShiftDoesNotMoveWhenHalfOfTheThrowsHit() {
        assertNull(oneSidedShift(thrown(8, 400.0, 500.0)))
        assertNotNull(oneSidedShift(thrown(9, 500.0, 400.0))) // 4 of 9
    }

    @Test
    fun oneSidedShiftMovesLargeTargetsEarlyInARealFourBallRound() {
        val targets = TargetPair(Circle(556.0, 254.0, 114.0), Circle(785.0, 254.0, 114.0))
        val xs = listOf(1024.0, 888.0, 975.0, 879.0, 985.0, 854.0, 965.0, 897.0)
        val ys = listOf(318.0, 353.0, 311.0, 335.0, 274.0, 336.0, 254.0, 322.0)
        val peaks =
            xs.zip(ys) { x, y ->
                runPeak(x, y).copy(targets = targets, result = evaluatePeak(peakAt(x, y), targets))
            }
        assertEquals(Shift(261.25, 66.0), oneSidedShift(peaks))
    }

    @Test
    fun ignoresATinyShift() {
        assertFalse(isWorthMoving(Shift(3.0, 3.0), 50.0))
        assertTrue(isWorthMoving(Shift(0.0, 5.0), 50.0))
    }

    @Test
    fun rescoreScoresEveryPeakAgainstTheShiftedTargetsInBothDirections() {
        // Low enough to be ignored before; high enough above to count before and not after.
        val low = runPeak(400.0, 420.0)
        val high = runPeak(800.0, 230.0)
        assertNull(low.result)
        assertFalse(high.result!!.hit)
        val (lowAfter, highAfter) = rescore(listOf(low, high), Shift(0.0, 100.0))
        assertTrue(lowAfter.result!!.hit)
        assertEquals(-170.0, highAfter.result!!.dyPx, 0.0)
        assertNull(rescore(listOf(runPeak(800.0, 390.0)), Shift(0.0, -100.0))[0].result)
    }

    @Test
    fun keepsEachThrowsRadiusTimeAndSegmentAndCountsStreaksAfresh() {
        val small = TargetPair(pair.left.copy(radiusPx = 20.0), pair.right.copy(radiusPx = 20.0))
        val peak = peakAt(400.0, 330.0)
        val thrownSmall = runPeak(400.0, 330.0, 1.0).copy(targets = small, result = evaluatePeak(peak, small))
        val after = rescore(listOf(thrownSmall, runPeak(800.0, 330.0, 2.0).copy(segment = 1)), Shift(0.0, 30.0))
        assertEquals(listOf(20.0, 50.0), after.map { it.result?.radiusPx })
        val (stats, throws) = rebuildRun(after, RoundTimeline()).let { it.stats to it.throws }
        assertEquals(2, stats.scored)
        assertEquals(2, stats.hits)
        assertEquals(2, stats.bestStreak)
        assertEquals(listOf(1.0 to 0, 2.0 to 1), throws.map { it.tSec to it.segment })
    }

    /** Four scored throws, 0.5 s apart from [tSec], [dyPx] below the targets. */
    private fun AutoCorrector.throws(
        tSec: Double,
        dyPx: Double = 20.0,
    ) {
        listOf(400.0, 800.0, 400.0, 800.0).forEachIndexed { i, x -> add(runPeak(x, 300 + dyPx, tSec + 0.5 * i)) }
    }

    /** A throw every second from [fromSec] through [toSec], alternating sides, so there is no drop. */
    private fun AutoCorrector.keepThrowing(
        fromSec: Int,
        toSec: Int,
        dyPx: Double = 20.0,
    ) {
        for (t in fromSec..toSec) add(runPeak(if (t % 2 == 0) 400.0 else 800.0, 300 + dyPx, t.toDouble()))
    }

    @Test
    fun waitsForTheWindowAfterTheFirstScoredThrowThenFiresOnce() {
        val a = AutoCorrector()
        a.arm()
        a.add(runPeak(400.0, 900.0, 0.0)) // too low: does not start the window
        a.throws(2.0)
        a.keepThrowing(4, 7)
        assertNull(a.take(2 + WINDOW_SEC - 0.1))
        assertEquals(Correction(Shift(0.0, 20.0), 0), a.take(2 + WINDOW_SEC))
        assertFalse(a.active) // corrected: nothing more is collected
        assertNull(a.take(100.0))
    }

    @Test
    fun movesTargetsThatAreOffToOneSideOfEveryThrowOnceThereAreEnough() {
        val a = AutoCorrector()
        a.arm()
        for (i in 0 until 7) a.add(runPeak(if (i % 2 == 0) 300.0 else 500.0, 320.0, i.toDouble()))
        assertNull(a.take(7.0))
        a.add(runPeak(500.0, 320.0, 7.0))
        val due = a.take(7.1)!!
        assertEquals(Correction(Shift(-200.0, 20.0), 0), due)
        assertEquals(
            setOf(Side.LEFT, Side.RIGHT),
            a
                .apply(due)
                .after
                .map { it.result?.side }
                .toSet(),
        )
    }

    @Test
    fun waitsPastTheWindowUntilThereAreEnoughThrows() {
        val a = AutoCorrector()
        a.arm()
        a.add(runPeak(400.0, 320.0, 0.0))
        assertNull(a.take(20.0))
        a.throws(21.0)
        assertNotNull(a.take(26.0))
    }

    @Test
    fun doesNotCorrectAgainAfterADropOncePerRun() {
        val a = AutoCorrector()
        a.arm()
        a.throws(0.0)
        val first = a.take(WINDOW_SEC)!!
        a.apply(first)
        assertFalse(a.active) // nothing more to collect
        a.checkDrop(1.5 + DROP_SEC + PEAK_LAG_SEC)
        a.add(runPeak(400.0, 280.0, 40.0)) // ignored once corrected
        a.throws(40.0, -30.0)
        a.keepThrowing(42, 45, -30.0)
        assertNull(a.take(40 + WINDOW_SEC))
        assertNull(a.take(100.0))
    }

    @Test
    fun startsTheFirstWindowOverAfterADropBeforeItWasTaken() {
        val a = AutoCorrector()
        a.arm()
        a.throws(0.0)
        a.checkDrop(1.5 + DROP_SEC + PEAK_LAG_SEC)
        assertNull(a.take(20.0))
        a.throws(20.0)
        a.keepThrowing(22, 25)
        assertEquals(4, a.take(25.0)?.from)
    }

    @Test
    fun doesNotCountLowPeaksAsThrows() {
        val a = AutoCorrector()
        a.arm()
        a.throws(0.0)
        a.add(runPeak(400.0, 900.0, 3.0))
        a.checkDrop(1.5 + DROP_SEC + PEAK_LAG_SEC)
        assertNull(a.take(20.0)) // the drop started the measurement over
    }

    @Test
    fun doesNothingUnlessArmedAndClearForgetsTheThrows() {
        val a = AutoCorrector()
        a.throws(0.0)
        assertNull(a.take(10.0))
        a.arm()
        a.throws(0.0)
        a.clear()
        assertNull(a.take(10.0))
        a.checkDrop(10.0)
        assertTrue(a.active)
        a.throws(10.0)
        a.disarm()
        a.checkDrop(30.0)
        assertNull(a.take(30.0))
    }

    @Test
    fun rebuildRunKeepsEachThrowsTempoClassAndMultiplier() {
        val peaks =
            listOf(
                runPeak(400.0, 300.0, 1.0).copy(tempo = TempoClass.ON_TEMPO, multiplier = 2),
                runPeak(800.0, 300.0, 2.0).copy(tempo = TempoClass.FAST),
                runPeak(400.0, 300.0, 3.0).copy(tempo = TempoClass.SLOW),
            )
        val stats = rebuildRun(rescore(peaks, Shift(0.0, 10.0)), RoundTimeline()).stats
        assertEquals(1, stats.onTempo)
        assertEquals(1, stats.fast)
        assertEquals(1, stats.slow)
        assertEquals(80, stats.bonusPoints) // the first throw, 10 px from the moved center, counts twice
    }
}
