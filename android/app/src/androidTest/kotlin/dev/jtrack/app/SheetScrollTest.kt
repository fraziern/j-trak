package dev.jtrack.app

import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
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

/** The scrolling the history's settings sheet uses, in a sheet whose list is longer than any screen. */
class SheetScrollTest {
    @get:Rule
    val compose = createComposeRule()

    private var open by mutableStateOf(true)

    private fun show() =
        compose.setContent {
            if (open) {
                ScrollingSheet({ open = false }, Modifier.testTag(LIST)) {
                    repeat(60) { Text("Row $it", Modifier.height(56.dp)) }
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
