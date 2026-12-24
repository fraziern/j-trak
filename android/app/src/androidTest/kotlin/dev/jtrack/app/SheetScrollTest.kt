package dev.jtrack.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import dev.jtrack.app.ui.sheetScroll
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

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun onlyASwipeThatStartsAtTheTopOfTheListMovesTheSheet() {
        compose.setContent {
            if (open) {
                ModalBottomSheet(onDismissRequest = { open = false }) {
                    Column(Modifier.testTag(LIST).sheetScroll()) {
                        repeat(60) { Text("Row $it", Modifier.height(56.dp)) }
                    }
                }
            }
        }
        val list = compose.onNodeWithTag(LIST)
        list.performTouchInput { swipeUp() } // opens the sheet fully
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

        // From the top: half open at most after the first, closed after the second.
        repeat(2) {
            if (open) list.performTouchInput { swipeDown() }
            compose.waitForIdle()
        }
        assertTrue("the sheet closes", !open)
    }
}
