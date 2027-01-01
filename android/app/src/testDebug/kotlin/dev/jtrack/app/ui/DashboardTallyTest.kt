package dev.jtrack.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.jtrack.app.pipeline.ShownRound
import dev.jtrack.app.settings.TextSize
import dev.jtrack.app.ui.dashboard.RoundDashboard
import dev.jtrack.core.game.RoundSteadiness
import dev.jtrack.core.game.parseExport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** On the dashboard, the points count up from 0 as the dots come in, once, and the whole picture is in sight. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w960dp-h411dp-420dpi")
class DashboardTallyTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var root: View

    private var round =
        parseExport(File("../../shared/golden/history-export.json").readText())
            .first { it.detail != null }
            .let { it.copy(record = it.record.copy(points = 12_345, steadiness = RoundSteadiness(4.5, 0, 26.2, 4))) }

    private fun points(): Int {
        val node = compose.onNode(hasText(" points", substring = true))
        val text =
            node
                .fetchSemanticsNode()
                .config
                .getOrNull(SemanticsProperties.Text)!!
                .first()
                .text
        return text.substringBefore(' ').toInt()
    }

    /** Drawn to `build/screens/`, to look at. */
    private fun draw(name: String) {
        val picture = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { root.draw(Canvas(picture)) }
        val file = File("build/screens/$name.png").also { it.parentFile?.mkdirs() }
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun open(textScale: Float = 1f) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            root = LocalView.current
            JTrakTheme { RoundDashboard(ShownRound(round, emptyList()), null, textScale, {}, Modifier.fillMaxSize()) }
        }
    }

    @Test
    fun thePointsCountUpWithTheDotsAndTheTabsStay() {
        open()
        assertEquals(0, points())
        val tab = compose.onNodeWithText("Picture").getUnclippedBoundsInRoot()
        val seen = mutableListOf(points())
        repeat(400) {
            compose.mainClock.advanceTimeByFrame()
            seen.add(points())
        }
        assertEquals(seen.sorted(), seen)
        assertTrue("counts through some numbers: ${seen.distinct()}", seen.distinct().size > 2)
        assertEquals(round.record.points, seen.last())
        draw("tally-end")
        assertEquals(tab, compose.onNodeWithText("Picture").getUnclippedBoundsInRoot())
    }

    private fun fits(
        size: TextSize,
        pattern: String? = null,
    ) {
        round = round.copy(record = round.record.copy(pattern = pattern))
        open(size.scale)
        compose.mainClock.advanceTimeBy(1000)
        draw("tally-${size.name.lowercase()}-${pattern ?: "balls"}")
        compose.onNodeWithText(pattern ?: "4 balls").assertIsDisplayed()
        compose.onNodeWithText("Round over").assertIsDisplayed()
        val tab = compose.onNodeWithText("Picture").getUnclippedBoundsInRoot()
        for (text in listOf("12345 points", "0:26.2 Streak (4x)")) {
            val at = compose.onNode(hasText(text)).getUnclippedBoundsInRoot()
            assertTrue("$text $at, $tab", at.right <= tab.left)
        }
    }

    @Test
    fun thePointsAndTheStreakFitBesideTheTabs() = fits(TextSize.NORMAL)

    @Test
    fun theyFitWithLargeText() = fits(TextSize.LARGE)

    @Test
    fun theyFitWithTheLargestText() = fits(TextSize.HUGE)

    /** The whole picture is in sight without scrolling, for the peaks and for the trails. */
    private fun pictureFits(
        name: String,
        textScale: Float = 1f,
    ) {
        open(textScale)
        for ((tab, words) in listOf("Peaks" to "Throw peaks on", "Trails" to "The path of every")) {
            compose.onNodeWithText(tab).performClick()
            compose.mainClock.advanceTimeBy(11_000)
            draw("picture-$name-${tab.lowercase()}")
            val plot = compose.onNode(hasContentDescription(words, substring = true))
            val whole = plot.getUnclippedBoundsInRoot()
            val seen = plot.fetchSemanticsNode().boundsInRoot
            with(compose.density) {
                assertEquals("$name $tab height", (whole.bottom - whole.top).toPx(), seen.height, 1.5f)
                assertEquals("$name $tab width", (whole.right - whole.left).toPx(), seen.width, 1.5f)
            }
        }
    }

    @Test
    fun theWholePictureShowsOnTheCoverScreen() = pictureFits("cover")

    @Test
    fun theWholePictureShowsWithTheLargestText() = pictureFits("cover-huge", TextSize.HUGE.scale)

    @Test
    @Config(qualifiers = "w411dp-h960dp-420dpi")
    fun theWholePictureShowsUpright() = pictureFits("upright")

    @Test
    @Config(qualifiers = "w840dp-h750dp-420dpi")
    fun theWholePictureShowsOnTheInnerScreen() = pictureFits("inner")

    @Test
    fun aPatternTakesThePlaceOfTheBallCount() = fits(TextSize.NORMAL, "552")

    @Test
    fun aLongPatternNameFits() = fits(TextSize.NORMAL, "Reverse cascade, 4 balls")

    @Test
    fun aLongPatternNameFitsWithTheLargestText() = fits(TextSize.HUGE, "Reverse cascade, 4 balls")

    @Test
    fun leavingTheDotsShowsAllThePointsAndTheyStay() {
        open()
        compose.onNodeWithText("Trails").performClick()
        compose.mainClock.advanceTimeBy(100)
        assertEquals(round.record.points, points())
        compose.onNodeWithText("Peaks").performClick()
        compose.mainClock.advanceTimeBy(50)
        assertEquals(round.record.points, points())
    }
}
