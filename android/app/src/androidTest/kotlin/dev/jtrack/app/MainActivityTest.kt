package dev.jtrack.app

import android.Manifest
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import dev.jtrack.app.settings.AppPrefs
import dev.jtrack.app.settings.SettingsStore
import dev.jtrack.app.ui.history.HISTORY_LIST
import dev.jtrack.core.game.Place
import dev.jtrack.core.game.SavedBox
import dev.jtrack.core.game.Settings
import dev.jtrack.core.game.defaultSettings
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** The whole app on a device with a front camera: the controls only show once camera frames reach the screen. */
@RunWith(AndroidJUnit4::class)
class MainActivityTest {
    @get:Rule(order = 0)
    val camera: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.CAMERA)

    @get:Rule(order = 1)
    val compose = createEmptyComposeRule()

    private val store = SettingsStore(InstrumentationRegistry.getInstrumentation().targetContext)
    private lateinit var activity: ActivityScenario<MainActivity>

    @Before
    fun clearSetup() = save(defaultSettings)

    private fun launch() {
        activity = ActivityScenario.launch(MainActivity::class.java)
        waitFor(hasContentDescription("Start"))
    }

    /** A round needs targets, so it starts from a setup saved earlier. */
    private fun launchWithTargets() {
        save(
            defaultSettings.copy(
                box = SavedBox(x1 = 440.0, y1 = 160.0, x2 = 840.0, y2 = 560.0, frameWidthPx = 1280.0, frameHeightPx = 720.0),
                target = Place(xFrac = 0.5, yFrac = 0.1),
                drillSec = 0, // untimed, so a slow emulator cannot run out of round
            ),
        )
        launch()
    }

    @After
    fun close() {
        activity.close()
        clearSetup()
    }

    @Test
    fun theFirstLaunchShowsTheSetupWizardUntilSkipped() {
        launch()
        waitFor(hasContentDescription("step 1 of 5", substring = true))
        compose.onNodeWithContentDescription("Skip tutorial").performClick()
        waitUntilGone(hasContentDescription("step 1 of 5", substring = true))
    }

    @Test
    fun theSecondTutorialStepAsksForThrows() {
        launch()
        waitFor(hasText("Ready"))
        compose.onNodeWithText("Ready").performClick()
        waitFor(hasContentDescription("step 2 of 5", substring = true))
        waitFor(hasContentDescription("0 of 4 throws", substring = true))
    }

    /** Editing makes default targets, so this needs no throws. */
    @Test
    fun theLastTutorialStepsFollowTheRailsOwnButtons() {
        launch()
        compose.onNodeWithContentDescription("Edit targets").performClick()
        waitFor(hasContentDescription("step 4 of 5", substring = true))
        compose.onNodeWithContentDescription("Done, edit targets").performClick()
        waitFor(hasContentDescription("step 5 of 5", substring = true))
        compose.onNodeWithContentDescription("Start").performClick()
        waitFor(hasContentDescription("Stop"))
        waitUntilGone(hasContentDescription("Skip tutorial"))
    }

    @Test
    fun aSavedSetupNeedsNoTutorial() {
        launchWithTargets()
        waitUntilGone(hasContentDescription("Skip tutorial"))
    }

    @Test
    fun theWholeRailFitsOnTheScreen() {
        launch()
        val screen = compose.onRoot().getUnclippedBoundsInRoot()
        for (name in listOf("Start", "Suggest targets", "Edit targets", "Settings", "Round history")) {
            val button = compose.onNodeWithContentDescription(name).getUnclippedBoundsInRoot()
            assertTrue("$name is cut off: $button on $screen", button.top >= screen.top && button.bottom <= screen.bottom)
        }
    }

    @Test
    fun aRoundStartsAndStops() {
        launchWithTargets()
        compose.onNodeWithContentDescription("Start").performClick()
        waitFor(hasContentDescription("Stop"))
        compose.onNodeWithContentDescription("Stop").performClick()
        waitFor(hasContentDescription("Start"))
    }

    @Test
    fun backCancelsACountdown() {
        launchWithTargets()
        compose.onNodeWithContentDescription("Start").performClick()
        waitFor(hasContentDescription("Stop"))
        pressBack()
        waitFor(hasContentDescription("Start"))
    }

    @Test
    fun backEndsARoundThenClosesItsSummary() {
        launchWithTargets()
        compose.onNodeWithContentDescription("Start").performClick()
        waitFor(hasText("0 pts")) // the countdown is over
        pressBack()
        waitFor(hasText("Round over"))
        pressBack()
        waitFor(hasContentDescription("Start"))
        waitUntilGone(hasText("Round over"))
    }

    @Test
    fun backClosesTheSettingsAndStaysInTheApp() {
        launchWithTargets()
        openSettings()
        pressBack()
        waitUntilGone(hasText("Tracker details"))
        waitFor(hasContentDescription("Start"))
    }

    @Test
    fun backClosesTheHistoryAndStaysInTheApp() {
        launchWithTargets()
        compose.onNodeWithContentDescription("Round history").performScrollTo().performClick()
        waitFor(hasTestTag(HISTORY_LIST))
        assertLightText("Import history")
        pressBack()
        waitUntilGone(hasTestTag(HISTORY_LIST))
        waitFor(hasContentDescription("Start"))
    }

    @Test
    fun aboutOpensFromTheSettingsAndBackStaysInTheApp() {
        launchWithTargets()
        openSettings()
        compose.onNodeWithText("About and licenses").performScrollTo().performClick()
        waitFor(hasText("About J-Trak"))
        pressBack()
        waitUntilGone(hasText("About J-Trak"))
        waitFor(hasContentDescription("Start"))
    }

    @Test
    fun leavingTheAppEndsTheRoundAndTheCameraComesBack() {
        launchWithTargets()
        compose.onNodeWithContentDescription("Start").performClick()
        waitFor(hasText("0 pts")) // the countdown is over
        val before = roundLogs()
        activity.moveToState(Lifecycle.State.CREATED)
        activity.moveToState(Lifecycle.State.RESUMED)
        waitFor(hasText("Ended early: the app left the screen"))
        // The log is saved with the settings the round was played with, though its camera is gone by then.
        compose.waitUntil(TIMEOUT_MS) { (roundLogs() - before).any { "\"threads\":${AppPrefs().detectThreads}}" in it.readText() } }
        compose.onNodeWithText("Done").performClick()
        waitFor(hasContentDescription("Start"))
        startOnceTheCameraIsBack()
    }

    @Test
    fun aChangedSettingIsSaved() {
        launch()
        openSettings()
        compose.onNodeWithText("Tracker details").performScrollTo().performClick()
        compose.waitUntil(TIMEOUT_MS) { runBlocking { store.load() }.hudVisible }
    }

    @Test
    fun resettingTheAppBringsTheTutorialBack() {
        launchWithTargets()
        openSettings()
        compose.onNodeWithText("Reset app").performScrollTo().performClick()
        compose.onNodeWithText("Reset").performClick()
        waitFor(hasContentDescription("step 1 of 5", substring = true))
        compose.waitUntil(TIMEOUT_MS) { runBlocking { store.load() } == defaultSettings }
    }

    @Test
    fun everyControlIsBigEnoughToTouch() {
        launch()
        assertTouchSizes() // the rail and the wizard
        openSettings()
        assertTouchSizes()
    }

    private fun roundLogs(): Set<File> {
        val dir = File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), "rounds")
        return dir.listFiles { f -> f.name.endsWith(".log.json") }.orEmpty().toSet()
    }

    /** Until the reopened camera delivers a frame, Start only says "Waiting for the camera": then it is pressed again. */
    private fun startOnceTheCameraIsBack() {
        repeat(START_TRIES) {
            compose.onNodeWithContentDescription("Start").performClick()
            try {
                compose.waitUntil(START_WAIT_MS) { isShown(hasContentDescription("Stop")) }
                return
            } catch (_: ComposeTimeoutException) {
                // not yet
            }
        }
        throw AssertionError("the camera did not come back")
    }

    /** Back goes to the window with the focus, so it waits until that is the app's; if it never is, it says whose it is. */
    private fun pressBack() {
        val giveUpMs = SystemClock.elapsedRealtime() + FOCUS_TIMEOUT_MS
        var windows = shell("dumpsys window")
        while (windows.lines().none { "mCurrentFocus=" in it && "net.nickfrazier.jtrak/" in it }) {
            if (SystemClock.elapsedRealtime() > giveUpMs) {
                val focus = windows.lines().filter { "mCurrentFocus" in it || "mFocusedApp" in it || "mFocusedWindow" in it }
                val shown = windows.lines().filter { Regex("Window #\\d+ Window\\{").containsMatchIn(it) }
                throw AssertionError("the app's window has no focus:\n" + (focus + shown).joinToString("\n") { it.trim() })
            }
            Thread.sleep(FOCUS_POLL_MS)
            windows = shell("dumpsys window")
        }
        Espresso.pressBack()
    }

    private fun shell(command: String): String {
        val output = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes().decodeToString() }
    }

    /** In the app itself, because each screen's own test gives it the theme: with the light one this text is dark. */
    private fun assertLightText(text: String) {
        compose.onNodeWithTag(HISTORY_LIST).performScrollToNode(hasText(text))
        val pixels = compose.onNodeWithText(text, useUnmergedTree = true).captureToImage().toPixelMap()
        val lightest = (0 until pixels.height).maxOf { y -> (0 until pixels.width).maxOf { x -> pixels[x, y].luminance() } }
        assertTrue("$text is too dark: $lightest", lightest > 0.5f)
    }

    private fun openSettings() {
        compose.onNodeWithContentDescription("Settings").performScrollTo().performClick()
        waitFor(hasText("Tracker details"))
    }

    /**
     * Compose's test clock sometimes asks for a layout while the live camera view is being laid out ("performMeasureAndLayout
     * called during measure layout", seen on a slow CI emulator); that passes on the next try.
     */
    private fun assertTouchSizes() {
        repeat(LAYOUT_TRIES - 1) {
            try {
                return checkTouchSizes()
            } catch (_: RuntimeException) {
                Thread.sleep(LAYOUT_RETRY_MS)
            }
        }
        checkTouchSizes()
    }

    private fun checkTouchSizes() {
        val controls = compose.onAllNodes(hasClickAction())
        val count = controls.fetchSemanticsNodes().size
        check(count > 0) { "no controls on the screen" }
        for (i in 0 until count) controls[i].assertWidthIsAtLeast(TOUCH_MIN).assertHeightIsAtLeast(TOUCH_MIN)
    }

    private fun isShown(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(TIMEOUT_MS) { isShown(matcher) }

    private fun waitUntilGone(matcher: SemanticsMatcher) = compose.waitUntil(TIMEOUT_MS) { !isShown(matcher) }

    private fun save(settings: Settings) =
        runBlocking {
            store.save(settings)
            store.savePrefs(AppPrefs())
        }

    private companion object {
        const val LAYOUT_TRIES = 3
        const val LAYOUT_RETRY_MS = 500L
        const val FOCUS_TIMEOUT_MS = 20_000L
        const val FOCUS_POLL_MS = 250L

        /** Loading the model and opening the camera take a while on a CI emulator. */
        const val TIMEOUT_MS = 60_000L
        const val START_WAIT_MS = 5_000L
        const val START_TRIES = 12
        val TOUCH_MIN = 48.dp
    }
}
