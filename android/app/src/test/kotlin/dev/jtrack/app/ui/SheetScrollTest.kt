package dev.jtrack.app.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class SheetScrollTest {
    private var scrolledPx = 0f
    private var nowMs = 10_000L
    private val pull = SheetPull({ nowMs }) { scrolledPx == 0f }

    /** Moves the finger by [yPx] over a list scrolled down by [scrolledPx]; returns what is left for the sheet. */
    private fun drag(
        yPx: Float,
        source: NestedScrollSource = NestedScrollSource.UserInput,
    ): Float {
        pull.onPreScroll(Offset(0f, yPx), source)
        val list = yPx.coerceAtMost(scrolledPx)
        scrolledPx -= list
        val left = Offset(0f, yPx - list)
        return (left - pull.onPostScroll(Offset(0f, list), left, source)).y
    }

    private fun lift() = runBlocking { pull.onPreFling(Velocity.Zero) }

    private fun flingLeft(yPxPerS: Float): Float =
        runBlocking {
            val left = Velocity(0f, yPxPerS)
            (left - pull.onPostFling(Velocity.Zero, left)).y
        }

    @Test
    fun aSwipeThatScrollsBackToTheTopDoesNotMoveTheSheet() {
        scrolledPx = 100f
        assertEquals(0f, drag(80f), 0f)
        assertEquals(0f, drag(80f), 0f) // reaches the top, 60 px too many
        assertEquals("still the same swipe", 0f, drag(80f), 0f)
        lift()
        assertEquals(0f, flingLeft(4000f), 0f)
    }

    @Test
    fun aFlickThatReachesTheTopOnItsOwnDoesNotMoveIt() {
        scrolledPx = 100f
        drag(20f)
        lift()
        assertEquals(0f, drag(200f, NestedScrollSource.SideEffect), 0f)
        assertEquals(0f, flingLeft(4000f), 0f)
    }

    @Test
    fun theNextSwipeFromTheTopMovesIt() {
        scrolledPx = 100f
        drag(150f)
        lift()
        nowMs += SHEET_REST_MS
        assertEquals(80f, drag(80f), 0f)
        lift()
        assertEquals(4000f, flingLeft(4000f), 0f)
    }

    @Test
    fun aQuickFlickAfterTheOneThatReachedTheTopDoesNotMoveIt() {
        scrolledPx = 100f
        drag(150f)
        lift()
        nowMs += SHEET_REST_MS - 1
        assertEquals(0f, drag(80f), 0f)
        assertEquals("the rest of that flick too", 0f, drag(80f), 0f)
        lift()
        assertEquals(0f, flingLeft(4000f), 0f)
    }

    @Test
    fun aSheetWhoseListNeverMovedCanBeSwipedAwayAtOnce() {
        assertEquals(80f, drag(80f), 0f)
    }

    @Test
    fun scrollingDownAndBackInOneSwipeDoesNotMoveIt() {
        drag(-100f)
        assertEquals(0f, drag(150f), 0f)
    }
}
