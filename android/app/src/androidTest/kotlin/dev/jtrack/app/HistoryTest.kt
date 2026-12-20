package dev.jtrack.app

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.jtrack.app.data.RoundDatabase
import dev.jtrack.app.data.RoundRepository
import dev.jtrack.app.pipeline.shownRoundOf
import dev.jtrack.app.ui.history.HISTORY_LIST
import dev.jtrack.app.ui.history.HistoryScreen
import dev.jtrack.core.game.APP_ANDROID
import dev.jtrack.core.game.StoredRound
import dev.jtrack.core.game.parseExport
import dev.jtrack.core.game.parseHistory
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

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

    private fun show(onExport: (android.net.Uri) -> Unit = {}) {
        compose.setContent {
            HistoryScreen(repo, null, 1f, onExport, {}, {}, Modifier.fillMaxSize())
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("rounds").fetchSemanticsNodes().isNotEmpty() }
    }

    /** Scrolls the list to the first node with this text (the lazy list has not composed it before). */
    private fun reveal(text: String) {
        compose.onNodeWithTag(HISTORY_LIST).performScrollToNode(hasText(text))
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

    @Test
    fun opensASavedRoundsDashboard() {
        show()
        reveal("Open")
        compose.onAllNodesWithText("Open").onFirst().performClick()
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
        val before = runBlocking { repo.records() }
        reveal("Edit")
        compose.onAllNodesWithText("Edit").onFirst().performClick()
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
        reveal("Delete")
        compose.onAllNodesWithText("Delete").onFirst().performClick()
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
    fun savesScreenshots() {
        show()
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null) ?: return

        fun shot(name: String) {
            val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
            java.io
                .File(dir, "$name.png")
                .outputStream()
                .use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        shot("history-top")
        reveal("Spread of peaks")
        shot("history-charts")
        reveal("Edit")
        shot("history-rounds")
        compose.onAllNodesWithText("Edit").onFirst().performClick()
        reveal("Save")
        shot("history-edit")
    }
}
