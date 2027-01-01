package dev.jtrack.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.jtrack.app.data.RoundDatabase
import dev.jtrack.app.data.RoundRepository
import dev.jtrack.app.pipeline.ShownRound
import dev.jtrack.app.ui.dashboard.RoundDashboard
import dev.jtrack.app.ui.history.HISTORY_LIST
import dev.jtrack.app.ui.history.HistoryScreen
import dev.jtrack.core.game.APP_ANDROID
import dev.jtrack.core.game.StoredRound
import dev.jtrack.core.game.parseExport
import dev.jtrack.core.game.parseHistory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The buttons of the dark screens can be read, and do not look switched off. Drawn to `build/screens/`, to look at. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w960dp-h411dp-420dpi")
class DarkScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var root: View

    private fun golden(name: String) = File("../../shared/golden/$name").readText()

    private fun show(content: @Composable () -> Unit) =
        compose.setContent {
            root = LocalView.current
            JTrakTheme { Box(Modifier.fillMaxSize().background(Color.Black)) { content() } }
        }

    private fun draw(name: String): Bitmap {
        compose.waitForIdle()
        val picture = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { root.draw(Canvas(picture)) }
        val file = File("build/screens/$name.png").also { it.parentFile?.mkdirs() }
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return picture
    }

    private fun assertReadable(
        picture: Bitmap,
        vararg texts: String,
    ) {
        for (text in texts) {
            // The text's own box, not its button's, whose outline has another color.
            val b = compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val light =
                (b.top.toInt() until b.bottom.toInt()).flatMap { y ->
                    (b.left.toInt() until b.right.toInt()).map { x -> Color(picture.getPixel(x, y)).luminance() }
                }
            val contrast = (light.max() + 0.05f) / (light.min() + 0.05f)
            assertTrue("\"$text\" has a contrast of only $contrast", contrast >= MIN_CONTRAST)
        }
    }

    @Test
    fun theHistorysButtonsAreReadable() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, RoundDatabase::class.java).build()
        val repo = RoundRepository(db)
        runBlocking {
            for (r in parseHistory(golden("history-records.json"))) repo.save(StoredRound(r.copy(app = APP_ANDROID), null))
        }
        show { HistoryScreen(repo, null, 1f, {}, {}, {}, Modifier.fillMaxSize()) }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("rounds").fetchSemanticsNodes().isNotEmpty() }
        assertReadable(draw("history-top"), "Customize", "Done")
        compose.onNodeWithTag(HISTORY_LIST).performScrollToNode(hasText("Show all", substring = true))
        compose.onNodeWithTag(HISTORY_LIST).performScrollToNode(hasText("Delete all rounds"))
        assertReadable(draw("history-end"), "Export history", "Import history", "Delete all rounds")
        db.close()
    }

    @Test
    fun theDashboardsButtonsAreReadable() {
        val round = parseExport(golden("history-export.json")).first()
        show { RoundDashboard(ShownRound(round, emptyList()), null, 1f, {}, Modifier.fillMaxSize()) }
        assertReadable(draw("dashboard-picture"), "Peaks", "Done")
        compose.onNodeWithText("Charts").performClick()
        assertReadable(draw("dashboard-charts"), "Direction", "Side", "Zoom +")
    }

    private companion object {
        /** What WCAG asks of normal text. */
        const val MIN_CONTRAST = 4.5f
    }
}
