package dev.jtrack.app

import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import dev.jtrack.app.ui.SHEET_REST_MS
import dev.jtrack.app.ui.ScrollingSheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private const val LIST = "sheet-list"

/** The scrolling both settings sheets use, in a sheet whose list is longer than any screen. */
class SheetScrollTest {
    @get:Rule
    val compose = createComposeRule()

    private var open by mutableStateOf(true)

    private fun show(rows: Int = 60) =
        compose.setContent {
            if (open) {
                ScrollingSheet({ open = false }, Modifier.testTag(LIST)) {
                    repeat(rows) { Text("Row $it", Modifier.height(56.dp)) }
                }
            }
        }

    @Test
    fun theFirstSwipeUpScrollsTheList() {
        show()
        val list = compose.onNodeWithTag(LIST)
        val top = list.getBoundsInRoot().top
        list.performTouchInput { swipeUp(startY = centerY, endY = centerY - 400, durationMillis = 600) }
        compose.onNodeWithText("Row 0").assertIsNotDisplayed()
        assertEquals("it was open all the way", top.value, list.getBoundsInRoot().top.value, 1f)
    }

    @Test
    fun aSwipeInTheSideMarginScrollsTheList() {
        show()
        val list = compose.onNodeWithTag(LIST)
        list.performTouchInput { swipeUp() }
        list.performTouchInput { swipeUp() }
        val top = list.getBoundsInRoot().top
        list.performTouchInput { swipe(Offset(4f, centerY), Offset(4f, centerY + 300), durationMillis = 300) }
        compose.waitForIdle()
        assertTrue("the sheet is open", open)
        assertEquals("the sheet stays", top.value, list.getBoundsInRoot().top.value, 1f)
    }

    /** The sheet settles for a moment each time the list stops gliding, and took a swipe that began in that moment. */
    @Test
    fun aSwipeRightAfterTheListStopsScrollsTheList() {
        show(rows = 25)
        val list = compose.onNodeWithTag(LIST)
        val top = list.getBoundsInRoot().top
        val range = list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        // The sheet settles for about 18 frames, from a frame or two after the list stops.
        for (gapFrames in listOf(3, 6, 9, 12, 15)) {
            compose.mainClock.autoAdvance = false
            list.performTouchInput { swipeUp(startY = centerY, endY = centerY - 300f, durationMillis = 50) }
            var frames = 0
            while (range.value() < range.maxValue() && frames++ < 300) compose.mainClock.advanceTimeByFrame()
            assertEquals("the list glided to its end", range.maxValue(), range.value(), 0f)
            repeat(gapFrames) { compose.mainClock.advanceTimeByFrame() }

            list.performTouchInput { swipe(center, center + Offset(0f, 300f), durationMillis = 200) }
            val scrolledPx = range.value()
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
            assertTrue("$gapFrames frames later: the sheet is open", open)
            assertTrue("$gapFrames frames later: the list got the swipe", scrolledPx < range.maxValue())
            assertEquals("$gapFrames frames later: the sheet stays", top.value, list.getBoundsInRoot().top.value, 1f)
        }
    }

    @Test
    fun onlyASwipeThatStartsAtTheTopOfTheListMovesTheSheet() {
        show()
        val list = compose.onNodeWithTag(LIST)
        list.performTouchInput { swipeUp(startY = centerY, endY = centerY - 400, durationMillis = 600) }
        compose.onNodeWithText("Row 0").assertIsNotDisplayed()
        val top = list.getBoundsInRoot().top

        // Back to the top of the list and far past it. If the list is further down than one swipe, the next ones start
        // below its top too, until one gets there.
        var swipes = 0
        while (runCatching { compose.onNodeWithText("Row 0").assertIsDisplayed() }.isFailure && swipes++ < 10) {
            list.performTouchInput { swipeDown() }
            compose.waitForIdle()
        }
        compose.onNodeWithText("Row 0").assertIsDisplayed()
        assertEquals("the sheet stays", top.value, list.getBoundsInRoot().top.value, 1f)

        // From the top, once the list has been still for a moment.
        Thread.sleep(SHEET_REST_MS + 100)
        list.performTouchInput { swipeDown() }
        compose.waitForIdle()
        assertTrue("the sheet closes", !open)
    }
}
