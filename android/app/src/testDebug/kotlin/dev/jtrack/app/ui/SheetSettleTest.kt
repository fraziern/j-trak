package dev.jtrack.app.ui

import android.app.Application
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val LIST = "sheet-list"

/**
 * The sheet settles for a moment, unseen, each time its list stops gliding, and used to take a swipe that began in that
 * moment, which closed it. Here and not with the tests on a device, because the CI emulator did not show the bug.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h914dp-420dpi")
class SheetSettleTest {
    @get:Rule
    val compose = createComposeRule()

    private var open by mutableStateOf(true)

    @Test
    fun aSwipeRightAfterTheListStopsScrollsTheList() {
        compose.setContent {
            if (open) {
                ScrollingSheet({ open = false }, Modifier.testTag(LIST)) {
                    repeat(25) { Text("Row $it", Modifier.height(56.dp)) }
                }
            }
        }
        val list = compose.onNodeWithTag(LIST)
        val top = list.getBoundsInRoot().top
        val range = list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        // The sheet settles for about 18 frames.
        for (gapFrames in listOf(0, 3, 6, 9, 12, 15, 18, 21)) {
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
}
