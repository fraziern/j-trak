package dev.jtrack.app

import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.jtrack.app.pipeline.HudState
import dev.jtrack.app.ui.Hud
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The slow detector's warning: an icon in a round, words between rounds. */
@RunWith(AndroidJUnit4::class)
class SlowIconTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(
        warning: String?,
        details: Boolean,
        inRound: Boolean,
    ) = compose.setContent { Hud(HudState(warning = warning), null, details, inRound, 1f, Modifier) }

    private fun icon() = compose.onNodeWithContentDescription("Tracking is slow")

    @Test
    fun inARoundItIsAnIconAndNoText() {
        show("detector slow", details = false, inRound = true)
        icon().assertIsDisplayed()
        compose.onNodeWithText("detector slow").assertDoesNotExist()
    }

    @Test
    fun withTheTrackerDetailsTheIconReplacesTheTextToo() {
        show("detector slow", details = true, inRound = true)
        icon().assertIsDisplayed()
        compose.onNodeWithText("detector slow").assertDoesNotExist()
    }

    @Test
    fun betweenRoundsItIsText() {
        show("detector slow", details = false, inRound = false)
        compose.onNodeWithText("detector slow").assertIsDisplayed()
        icon().assertDoesNotExist()
    }

    @Test
    fun aFastDetectorShowsNothing() {
        show(null, details = false, inRound = true)
        icon().assertDoesNotExist()
    }
}
