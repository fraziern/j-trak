package dev.jtrack.core.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Translated from `src/game/roundAnalysis.test.ts`. */
class RoundAnalysisTest {
    private fun at(
        tSec: Double,
        side: Side? = null,
        hit: Boolean = true,
        upRadii: Double = 0.0,
    ) = RoundThrow(tSec, 0, side ?: if (tSec % 2 < 1) Side.LEFT else Side.RIGHT, hit, 10, 0.0, 0.0, upRadii, 0.0)

    /** [n] throws 0.5 s apart from [fromSec]. */
    private fun steady(
        fromSec: Double,
        n: Int,
        side: Side? = null,
        upRadii: Double = 0.0,
    ) = List(n) { at(fromSec + it * 0.5, side = side, upRadii = upRadii) }

    private fun near(
        expected: Double,
        actual: Double?,
        tol: Double = 1e-5,
    ) {
        assertNotNull(actual)
        assertTrue("expected $expected, got $actual", abs(expected - actual!!) <= tol)
    }

    @Test
    fun `runLengths splits the throws at each gap of 2 s or more`() {
        assertEquals(listOf(3, 2, 1), runLengths(listOf(0.0, 0.5, 1.0, 3.5, 4.0, 8.0)))
        assertEquals(emptyList<Int>(), runLengths(emptyList()))
    }

    @Test
    fun `runLengths keeps a gap just under 2 s inside the run`() {
        assertEquals(listOf(3), runLengths(listOf(0.0, 1.9, 3.8)))
    }

    @Test
    fun `counts drops, runs and the drop rate`() {
        val a = analyzeRound(steady(1.0, 10) + steady(8.5, 4), 20.0)
        assertEquals(2, a.drops)
        near(6.0, a.dropsPerMin)
        assertEquals(10, a.longestRun)
        assertEquals(7.0, a.meanRun!!, 0.0)
    }

    @Test
    fun `has no drops in an unbroken round and none to rate without throws`() {
        val a = analyzeRound(steady(1.0, 20), 11.0)
        assertEquals(0, a.drops)
        assertEquals(0.0, a.dropsPerMin!!, 0.0)
        assertEquals(20, a.longestRun)
        assertEquals(1.0, a.activeFrac!!, 0.0)
        val none = analyzeRound(emptyList(), 30.0)
        assertEquals(0, none.drops)
        assertNull(none.dropsPerMin)
        assertEquals(0, none.longestRun)
        assertNull(none.meanRun)
        assertNull(none.spreadTargetRadii)
        assertNull(none.bpm)
    }

    @Test
    fun `gives the tempo from the gaps between throws only`() {
        val a = analyzeRound(steady(1.0, 8) + steady(20.0, 8), 30.0)
        near(120.0, a.bpm)
        near(0.0, a.bpmSdPct)
    }

    @Test
    fun `measures the spread from the target and about the peaks' own center`() {
        val a = analyzeRound(steady(1.0, 12, upRadii = 1.0), 8.0)
        near(1.0, a.spreadTargetRadii)
        near(0.0, a.spreadOwnRadii)
        near(0.0, a.heightSdRadii)
        near(0.0, a.widthSdRadii)
    }

    @Test
    fun `splits the own spread into height and sideways parts`() {
        val throws =
            steady(1.0, 12).mapIndexed { i, t ->
                t.copy(side = Side.LEFT, upRadii = if (i % 2 == 0) 0.5 else -0.5, outRadii = 0.0)
            }
        val a = analyzeRound(throws, 8.0)
        assertTrue(a.heightSdRadii!! > 0.4)
        near(0.0, a.widthSdRadii)
        near(a.heightSdRadii!!, a.spreadOwnRadii)
    }

    @Test
    fun `compares the last third with the first for accuracy and spread`() {
        val early = steady(0.0, 6, side = Side.LEFT)
        val late =
            steady(6.0, 6).mapIndexed { i, t ->
                t.copy(side = Side.LEFT, hit = i % 2 == 0, upRadii = if (i % 2 == 0) 1.0 else -1.0)
            }
        val a = analyzeRound(early + late, 9.0)
        near(-0.5, a.accuracyChange)
        assertTrue(a.spreadChange!! > 0.5)
    }

    @Test
    fun `does not depend on the order of the throws`() {
        val throws = steady(1.0, 10) + steady(8.5, 4)
        assertEquals(analyzeRound(throws, 20.0), analyzeRound(throws.reversed(), 20.0))
    }

    @Test
    fun `leaves the change null when a third has too few throws`() {
        val a = analyzeRound(steady(0.0, 2), 30.0)
        assertNull(a.accuracyChange)
        assertNull(a.spreadChange)
    }
}
