package dev.jtrack.app

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.jtrack.app.data.RoundDatabase
import dev.jtrack.app.data.RoundRepository
import dev.jtrack.app.pipeline.shownRoundOf
import dev.jtrack.app.settings.TextSize
import dev.jtrack.app.ui.history.HISTORY_LIST
import dev.jtrack.app.ui.history.HISTORY_SETTINGS_SHEET
import dev.jtrack.app.ui.history.HistoryScreen
import dev.jtrack.app.ui.history.ROUND_CARD
import dev.jtrack.app.ui.history.THUMB_DESCRIPTION
import dev.jtrack.core.game.APP_ANDROID
import dev.jtrack.core.game.DEFAULT_HISTORY_CHARTS
import dev.jtrack.core.game.RoundThrow
import dev.jtrack.core.game.Side
import dev.jtrack.core.game.StoredRound
import dev.jtrack.core.game.parseExport
import dev.jtrack.core.game.parseHistory
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.util.Random
import kotlin.math.hypot

/**
 * The history screen on a device, over a real (in-memory) database holding the web app's golden rounds: 40 rounds
 * of this app (one with a saved dashboard) and the web export's three rounds from the other app.
 */
@RunWith(AndroidJUnit4::class)
class HistoryTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var db: RoundDatabase
    private lateinit var repo: RoundRepository

    private fun asset(name: String) =
        InstrumentationRegistry
            .getInstrumentation()
            .context.assets
            .open(name)
            .bufferedReader()
            .use { it.readText() }

    @Before
    fun seed() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), RoundDatabase::class.java).build()
        repo = RoundRepository(db)
        runBlocking {
            repo.import(asset("history-export.json")) // three rounds of the web app
            parseHistory(asset("history-records.json")).forEach {
                repo.save(StoredRound(it.copy(app = APP_ANDROID), null))
            }
            // The newest round of this app has a dashboard to open.
            val withDetail = parseExport(asset("history-export.json")).first()
            val record = withDetail.record.copy(endedAtMs = 1_800_000_000_000, app = APP_ANDROID, pattern = "441", balls = 3)
            repo.save(StoredRound(record, withDetail.detail))
        }
    }

    @After
    fun close() = db.close()

    private fun show(textScale: Float = 1f) {
        compose.setContent {
            var charts by remember { mutableStateOf(DEFAULT_HISTORY_CHARTS) }
            var thumbnails by remember { mutableStateOf(true) }
            HistoryScreen(
                repo,
                null,
                textScale,
                {},
                {},
                {},
                Modifier.fillMaxSize(),
                charts = charts,
                onChart = { id, on -> charts = if (on) charts + id else charts - id },
                thumbnails = thumbnails,
                onThumbnails = { thumbnails = it },
                // The golden rounds were played on 2023-11-14 to 16.
                today = LocalDate.of(2023, 11, 20),
            )
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("rounds").fetchSemanticsNodes().isNotEmpty() }
    }

    /** Scrolls the list to the first node with this text (the lazy list has not composed it before). */
    private fun reveal(text: String) {
        compose.onNodeWithTag(HISTORY_LIST).performScrollToNode(hasText(text))
    }

    private fun revealCards() {
        compose.onNodeWithTag(HISTORY_LIST).performScrollToNode(hasTestTag(ROUND_CARD))
    }

    /** Picks an item of the newest round's menu. */
    private fun pickInMenu(item: String) {
        revealCards()
        compose.onAllNodesWithContentDescription("Edit or delete").onFirst().performClick()
        compose.onNodeWithText(item).performClick()
    }

    @Test
    fun theThumbnailsCanBeSwitchedOff() {
        show()
        // The newest round has its peaks; the ones after it were saved without.
        compose.onNodeWithTag(HISTORY_LIST).performScrollToNode(hasContentDescription(THUMB_DESCRIPTION))
        reveal("No plot")
        compose.onNodeWithText("Settings").performClick()
        inSheet("Peak thumbnails").performScrollTo().assertIsOn().performClick()
        inSheet("Peak thumbnails").assertIsOff()
        Espresso.pressBack()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag(HISTORY_SETTINGS_SHEET).fetchSemanticsNodes().isEmpty() }
        revealCards()
        assertTrue(runCatching { reveal("No plot") }.isFailure)
        revealCards()
        compose.onAllNodesWithContentDescription(THUMB_DESCRIPTION).assertCountEquals(0)
    }

    @Test
    fun showsThisAppsTotalsAndFiltersAndKeepsTheOtherAppApart() {
        show()
        compose.onNodeWithText("Round history").assertIsDisplayed()
        // 41 rounds of this app, not the web app's 3 as well.
        compose.onNodeWithText("41").assertIsDisplayed()
        compose.onNodeWithText("This app").assertIsDisplayed()
        compose.onNodeWithText("The web app").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("3").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("This app").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("41").fetchSemanticsNodes().isNotEmpty() }
        reveal("Show all 41 rounds")
        compose.onNodeWithText("Show all 41 rounds").performClick()
        reveal("Show the newest 30 only")
        compose.onNodeWithText("Show the newest 30 only").assertIsDisplayed()
    }

    private fun inSheet(text: String) = compose.onNode(hasText(text) and hasAnyAncestor(hasTestTag(HISTORY_SETTINGS_SHEET)))

    @Test
    fun onlyASwipeFromTheTopOfTheSettingsClosesThem() {
        show()
        compose.onNodeWithText("Settings").performClick()
        val list = compose.onNodeWithTag(HISTORY_SETTINGS_SHEET)
        list.performTouchInput { swipeUp() } // opens the sheet fully
        inSheet("Round cards").performScrollTo()
        // A little down the list, then one swipe that goes far past its top.
        list.performTouchInput { swipeUp(startY = bottom - 1, endY = bottom - 200, durationMillis = 600) }
        list.performTouchInput { swipeDown() }
        compose.waitForIdle()
        inSheet("Round cards").assertIsDisplayed()
        // From the top: at most half open after the first, closed after the second.
        repeat(2) {
            if (compose.onAllNodesWithTag(HISTORY_SETTINGS_SHEET).fetchSemanticsNodes().isNotEmpty()) {
                list.performTouchInput { swipeDown() }
                compose.waitForIdle()
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithTag(HISTORY_SETTINGS_SHEET).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun showsTheDefaultChartsAndTheOthersWhenSwitchedOn() {
        show()
        for (id in DEFAULT_HISTORY_CHARTS) reveal(id.title)
        assertTrue(runCatching { reveal("Tempo") }.isFailure)
        compose.onNodeWithText("Settings").performClick()
        inSheet("Tempo").performScrollTo().performClick()
        inSheet("Accuracy").performScrollTo().performClick()
        inSheet("Tempo").assertIsOn()
        Espresso.pressBack()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag(HISTORY_SETTINGS_SHEET).fetchSemanticsNodes().isEmpty() }
        reveal("Tempo")
        assertTrue(runCatching { reveal("Accuracy") }.isFailure)
    }

    @Test
    fun theCalendarStaysWhenNoRoundMatchesTheFilters() {
        show()
        // The golden rounds of two minutes were all a 531.
        compose.onNodeWithText("2:00").performClick()
        compose.onNodeWithText("441").performClick()
        reveal("No rounds match.")
        reveal("Practice calendar")
        compose.onNodeWithText("3 of the last 30 days", substring = true).assertExists()
    }

    @Test
    fun backClosesADashboardBeforeTheHistory() {
        show()
        revealCards()
        compose.onAllNodesWithTag(ROUND_CARD).onFirst().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Numbers").fetchSemanticsNodes().isNotEmpty() }
        Espresso.pressBack()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Round history").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun opensASavedRoundsDashboard() {
        show()
        revealCards()
        compose.onAllNodesWithTag(ROUND_CARD).onFirst().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Peaks").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithText("Round history").assertIsDisplayed()
        // The other app's rounds are not in the comparison.
        runBlocking {
            val newest = repo.records().last()
            val shown = repo.shownRoundOf(newest)
            assertNotNull(shown)
            assertEquals(41 - 1, shown!!.earlier.size)
        }
    }

    @Test
    fun editsTheBallsAndPatternOfARound() {
        show()
        runBlocking { repo.fillStops() } // or the screen does, which changes them too
        val before = runBlocking { repo.records() }
        pickInMenu("Edit")
        reveal("Save")
        compose.onAllNodesWithText("9").onLast().performClick()
        compose.onNodeWithText("Save").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Save").fetchSemanticsNodes().isEmpty() }
        val changed = runBlocking { repo.records() }.zip(before).filter { (a, b) -> a != b }
        assertEquals(1, changed.size)
        assertEquals(9, changed.single().first.balls)
        assertEquals(changed.single().second.copy(balls = 9), changed.single().first)
    }

    @Test
    fun deletesARoundAfterAskingAndClearsEverything() {
        show()
        val before = runBlocking { repo.records().size }
        pickInMenu("Delete")
        compose.onNode(hasText("Delete") and hasAnyAncestor(isDialog())).performClick()
        compose.waitUntil(5_000) { runBlocking { repo.records().size } == before - 1 }
        reveal("Delete all rounds")
        compose.onNodeWithText("Delete all rounds").performClick()
        compose.onNode(hasText("Delete all") and hasAnyAncestor(isDialog())).performClick()
        compose.waitUntil(5_000) { runBlocking { repo.records().isEmpty() } }
        compose.onNodeWithText("No rounds yet. Finish a round and it is saved here.").assertIsDisplayed()
    }

    /** Not a check: writes pictures of the screen to the app's files folder, to look at (see android/LIVE-TESTS.md). */
    @Test
    fun savesScreenshots() = saveScreenshots("", 1f)

    @Test
    fun savesScreenshotsWithHugeText() = saveScreenshots("huge-", TextSize.HUGE.scale)

    /** Newer rounds with as many peaks as real ones, from tight to loose, so the pictures show real plots. */
    private fun seedPlayedRounds() =
        runBlocking {
            val golden = parseExport(asset("history-export.json")).first()
            val random = Random(1)
            for ((i, spread) in listOf(0.7, 0.5, 0.35, 0.25).withIndex()) {
                val throws =
                    List(80) { n ->
                        val up = random.nextGaussian() * spread
                        val out = random.nextGaussian() * spread
                        val side = if (n % 2 == 0) Side.LEFT else Side.RIGHT
                        RoundThrow(n * 0.7, 0, side, hypot(up, out) <= 1, 20, 0.0, 0.0, up, out)
                    }
                val hits = throws.count { it.hit }
                val record =
                    golden.record.copy(
                        endedAtMs = 1_800_000_100_000 + i * 200_000,
                        app = APP_ANDROID,
                        points = hits * 21,
                        hits = hits,
                        throws = throws.size,
                        balls = 3,
                        pattern = "3",
                    )
                repo.save(StoredRound(record, golden.detail!!.copy(throws = throws)))
            }
        }

    private fun saveScreenshots(
        prefix: String,
        textScale: Float,
    ) {
        seedPlayedRounds()
        show(textScale)
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null) ?: return

        fun shot(name: String) {
            val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
            java.io
                .File(dir, "$prefix$name.png")
                .outputStream()
                .use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        shot("history-top")
        reveal("Spread of peaks")
        shot("history-charts")
        reveal("Practice calendar")
        shot("history-calendar")
        compose.onNodeWithText("Settings").performClick()
        inSheet("Tempo").assertExists()
        Thread.sleep(1_000) // the sheet slides and fades in
        // The sheet is a window of its own, so this is a picture of the whole screen.
        val panel = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        java.io.File(dir, "${prefix}history-panel.png").outputStream().use {
            panel.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
        Espresso.pressBack()
        reveal("Show all 45 rounds") // so that the cards then come in from the top
        reveal("1,680 pts") // the newest
        compose.waitForIdle()
        Thread.sleep(500) // the plots are read off the main thread
        shot("history-rounds")
        pickInMenu("Edit")
        reveal("Save")
        shot("history-edit")
    }
}
