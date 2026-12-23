package dev.jtrack.app

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.jtrack.app.ui.CameraAccessCard
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The card shown without the camera permission. The system's own question is checked by hand (LIVE-TESTS.md). */
@RunWith(AndroidJUnit4::class)
class CameraAccessCardTest {
    @get:Rule
    val compose = createComposeRule()

    private val pressed = mutableListOf<String>()

    private fun show(access: CameraAccess) =
        compose.setContent {
            CameraAccessCard(access, { pressed += "ask" }, { pressed += "settings" }, { pressed += "history" })
        }

    private fun press(label: String) = compose.onNodeWithText(label).assertHeightIsAtLeast(48.dp).performClick()

    @Test
    fun theReasonComesBeforeTheQuestion() {
        show(CameraAccess.ASK)
        compose.onNodeWithText("Nothing leaves the phone", substring = true).assertIsDisplayed()
        press("Continue")
        press("Round history")
        assertEquals(listOf("ask", "history"), pressed)
    }

    @Test
    fun aRefusalCanBeTakenBack() {
        show(CameraAccess.DENIED)
        press("Allow the camera")
        assertEquals(listOf("ask"), pressed)
    }

    @Test
    fun aBlockOpensTheSettings() {
        show(CameraAccess.BLOCKED)
        press("Open settings")
        assertEquals(listOf("settings"), pressed)
    }
}
