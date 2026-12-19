package dev.jtrack.core.game

import org.junit.Assert.assertEquals
import org.junit.Test

/** Port of `src/game/drop.test.ts`. */
class DropTest {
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
