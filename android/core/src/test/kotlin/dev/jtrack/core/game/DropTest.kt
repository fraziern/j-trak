package dev.jtrack.core.game

import org.junit.Assert.assertEquals
import org.junit.Test

/** Port of `src/game/drop.test.ts`. */
class DropTest {
    private fun throwsAt(vararg tSec: Double) = tSec.map { RoundThrow(it, 0, Side.LEFT, true, 10, 0.0, 0.0, 0.0, 0.0) }

    @Test
    fun aStopIsAGapOfOneAndAHalfSecondsAlsoAtTheEnd() {
        // 1.4 s is missed throws; 1.5 s and the quiet end are stops.
        val throws = throwsAt(1.0, 1.5, 2.9, 3.4, 4.9, 5.4)
        assertEquals(RoundStops(2, 4), roundStops(throws, 7.0))
        assertEquals(RoundStops(1, 4), roundStops(throws.reversed(), 6.0))
        assertEquals(RoundStops(0, 0), roundStops(emptyList(), 30.0))
    }

    @Test
    fun saysHowManyStops() {
        assertEquals(listOf("0 stops/drops", "1 stop/drop", "2 stops/drops"), listOf(0, 1, 2).map { stopsText(it) })
    }

    @Test
    fun isEachGapOfTheDropLengthOrMoreAndAQuietEnd() {
        assertEquals(
            listOf(Period(5.5, 8.0), Period(8 + DROP_SEC - 0.1, 20.0)),
            dropPeriods(listOf(8.0, 5.0, 5.5, 8 + DROP_SEC - 0.1), 20.0),
        )
    }

    @Test
    fun countsAGapOfExactlyTheDropLength() {
        assertEquals(listOf(Period(1.0, 1 + DROP_SEC)), dropPeriods(listOf(1.0, 1 + DROP_SEC), 1 + DROP_SEC))
    }

    @Test
    fun leavesOutTheWaitBeforeTheFirstThrowAndHasNoneWithoutThrows() {
        assertEquals(emptyList<Period>(), dropPeriods(listOf(10.0, 10.5), 11.0))
        assertEquals(emptyList<Period>(), dropPeriods(emptyList(), 30.0))
    }
}
