package dev.jtrack.app.ui

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PatternRowTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theCheckKeySavesThePatternAndClosesTheKeyboard() {
        var pattern by mutableStateOf("")
        val saved = mutableListOf<String>()
        var hidden = 0
        val keyboard =
            object : SoftwareKeyboardController {
                override fun show() = Unit

                override fun hide() {
                    hidden++
                }
            }
        compose.setContent {
            CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                PatternRow(pattern, enabled = true) {
                    saved += it
                    pattern = it
                }
            }
        }
        val field = compose.onNode(hasSetTextAction())
        field.performClick()
        field.performTextInput("531")
        assertEquals(0, hidden)
        field.performImeAction()
        compose.waitForIdle()
        assertEquals(listOf("531"), saved)
        assertEquals(1, hidden)
    }
}
