package dev.jtrack.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.jtrack.app.pipeline.LiveGame
import dev.jtrack.app.settings.TextSize
import dev.jtrack.core.game.ArcadeKind
import dev.jtrack.core.game.ArcadePopup
import dev.jtrack.core.game.BALL_COUNTS
import dev.jtrack.core.game.RoundMode
import dev.jtrack.core.game.RoundPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

private const val COVER = "w960dp-h411dp-420dpi"
private const val INNER = "w832dp-h282dp-420dpi" // the inner screen's part under the picture
private const val SPLIT = "w400dp-h200dp-420dpi"
private const val NARROWEST_WIDE_PANEL = "w781dp-h282dp-420dpi" // 780 dp comes out a pixel short
private val ALL =
    listOf("Settings", "Round history", "Start", "Edit targets", "Suggest targets", "Mode: basic", "Mode: beat", "Mode: sniper")

/** The controls beside and under the picture. Each layout is also drawn to `build/controls/`, to look at. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class ControlsTest {
    @get:Rule
    val compose = createComposeRule()

    private val game = LiveGame().also { it.onFrame(1, 1280, 720) }
    private var controls by mutableStateOf(game.snapshot().controls())
    private var menuOpened = false
    private var historyOpened = false
    private lateinit var root: View
    private val placed = mutableMapOf<WizardStep, Rect>()

    private fun running() {
        val s = controls.summary.copy(totalScore = 12_340, hits = 114, scored = 127, streak = 16, bestStreak = 38)
        controls = controls.copy(summary = s, round = controls.round.copy(phase = RoundPhase.RUNNING, clockSec = 102, timed = false))
    }

    private fun showBars() =
        show {
            Row(Modifier.fillMaxSize().background(Color.Black), Arrangement.SpaceBetween) {
                SetupBar(game, controls, { menuOpened = true }, { historyOpened = true })
                PlayBar(game, controls) { step, at -> placed[step] = at }
            }
        }

    private fun showPanel(textScale: Float = 1f) =
        show {
            ControlPanel(game, controls, {
                menuOpened = true
            }, { historyOpened = true }, textScale, { step, at -> placed[step] = at }, Modifier.fillMaxSize().background(Color.Black))
        }

    private fun show(content: @Composable () -> Unit) =
        compose.setContent {
            root = LocalView.current
            JTrakTheme(content)
        }

    private fun press(name: String) {
        compose.onNodeWithContentDescription(name, substring = true).performClick()
        controls = game.snapshot().controls()
        compose.waitForIdle()
    }

    private fun draw(name: String) {
        val file = File("build/controls/$name.png").also { it.parentFile?.mkdirs() }
        compose.waitForIdle()
        val picture = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { root.draw(Canvas(picture)) }
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Everything is on the screen, big enough to touch, and no control covers another. */
    private fun assertLaidOut(names: List<String>) {
        val screen = compose.onRoot().getUnclippedBoundsInRoot()
        val at = names.associateWith { compose.onNodeWithContentDescription(it).getUnclippedBoundsInRoot() }
        for ((name, b) in at) {
            assertTrue("$name is cut off: $b", b.left >= screen.left && b.top >= screen.top)
            assertTrue("$name is cut off: $b", b.right <= screen.right && b.bottom <= screen.bottom)
            for ((other, o) in at) {
                if (other == name) continue
                val apart = b.right <= o.left || o.right <= b.left || b.bottom <= o.top || o.bottom <= b.top
                assertTrue("$name covers $other", apart)
            }
        }
        val pressable = compose.onAllNodes(hasClickAction())
        for (i in pressable.fetchSemanticsNodes().indices) pressable[i].assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
    }

    @Test
    @Config(qualifiers = COVER)
    fun theBarsFitTheCoverScreen() {
        showBars()
        assertLaidOut(ALL)
        compose.onNodeWithContentDescription("Start").assertHeightIsAtLeast(72.dp)
        draw("cover")
    }

    @Test
    @Config(qualifiers = COVER)
    fun stopIsWhereStartWasAndTheRestIsGone() {
        showBars()
        val start = compose.onNodeWithContentDescription("Start").getUnclippedBoundsInRoot()
        running()
        assertEquals(start, compose.onNodeWithContentDescription("Stop").getUnclippedBoundsInRoot())
        for (name in ALL) compose.onNodeWithContentDescription(name).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = COVER)
    fun theControlsChangeTheGame() {
        showBars()
        press("Balls: 3")
        assertEquals(4, game.options().ballCount)
        press("Balls: 4")
        press("Balls: 5")
        assertEquals("after the last comes the first", 3, game.options().ballCount)
        val length = controls.round.drillSec
        press("Round length")
        assertTrue(controls.round.drillSec != length)
        press("Mode: sniper")
        assertEquals(RoundMode.SNIPER, game.options().roundMode)
        compose.onNodeWithContentDescription("Mode: sniper").assertIsSelected()
        compose.onNodeWithContentDescription("Edit targets").assertIsOff()
        press("Edit targets")
        compose.onNodeWithContentDescription("Done, edit targets").assertIsOn()
        draw("cover-editing")
        press("Settings")
        assertTrue(menuOpened)
        assertFalse(historyOpened)
        press("Round history")
        assertTrue(historyOpened)
    }

    private fun setPattern(text: String) {
        game.setPattern(text)
        controls = game.snapshot().controls()
        compose.waitForIdle()
    }

    @Test
    @Config(qualifiers = COVER)
    fun thePatternShowsUnderTheBallCount() {
        showBars()
        val plain = compose.onNodeWithContentDescription("Balls: 3. Tap to change.").getUnclippedBoundsInRoot()
        setPattern("552")
        val name = "Balls: 4. Tap to change. Pattern: 552."
        val taller = compose.onNodeWithContentDescription(name).getUnclippedBoundsInRoot()
        assertTrue("room for a second line: $plain, $taller", taller.bottom - taller.top >= plain.bottom - plain.top + 12.dp)
        assertLaidOut(ALL + name)
        draw("cover-pattern")
        press("Balls: 4")
        compose.onNodeWithContentDescription("Balls: 5. Tap to change.").assertExists() // 552 is for 4 balls
        setPattern("Mills Mess with a long name")
        assertLaidOut(ALL + "Balls: 5. Tap to change. Pattern: ${game.options().pattern}.")
        draw("cover-pattern-long")
    }

    @Test
    @Config(qualifiers = NARROWEST_WIDE_PANEL)
    fun thePatternFitsUnderThePicture() {
        showPanel()
        setPattern("552")
        assertLaidOut(ALL + "Balls: 4. Tap to change. Pattern: 552.")
        draw("inner-pattern")
    }

    @Test
    @Config(qualifiers = COVER)
    fun theTutorialKnowsWhereItsButtonsAre() {
        showBars()
        compose.waitForIdle()
        assertEquals(setOf(WizardStep.SUGGEST, WizardStep.ADJUST, WizardStep.START), placed.keys)
    }

    @Test
    @Config(qualifiers = "w960dp-h200dp-420dpi")
    fun startIsInReachInAShortWindow() {
        showBars()
        val screen = compose.onRoot().getUnclippedBoundsInRoot()
        assertTrue(compose.onNodeWithContentDescription("Start").getUnclippedBoundsInRoot().bottom <= screen.bottom)
    }

    @Test
    @Config(qualifiers = INNER)
    fun thePanelFitsUnderThePicture() {
        showPanel()
        assertLaidOut(ALL)
        draw("inner")
    }

    @Test
    @Config(qualifiers = NARROWEST_WIDE_PANEL)
    fun theNarrowestWidePanelHasRoomForAllItsButtons() {
        showPanel()
        assertLaidOut(ALL + listOf("Balls: 3. Tap to change.", "Round length: 1 min. Tap to change."))
        draw("narrowest-wide")
    }

    @Test
    @Config(qualifiers = INNER)
    fun aRoundsClockAndScoreFitAtTheLargestTextSize() {
        showPanel(TextSize.HUGE.scale)
        running()
        val stop = compose.onNodeWithContentDescription("Stop").getUnclippedBoundsInRoot()
        val screen = compose.onRoot().getUnclippedBoundsInRoot()
        val clock = compose.onNodeWithText("1:42 \u2191").getUnclippedBoundsInRoot()
        assertTrue("$clock", clock.left >= stop.right && clock.right <= screen.right && clock.top >= screen.top)
        val points = compose.onNodeWithText("12340 pts").getUnclippedBoundsInRoot()
        assertTrue("$points", points.left >= stop.right && points.right <= screen.right)
        draw("inner-round-huge")
    }

    private val groove = ArcadePopup(ArcadeKind.GROOVE, "", 60)

    private fun milestoneTop(): Float? =
        compose
            .onAllNodesWithText("60 on tempo")
            .fetchSemanticsNodes()
            .firstOrNull()
            ?.positionInRoot
            ?.y

    /** The milestone comes out right under the score, all of it on the screen, and goes away without moving the score. */
    private fun assertMilestoneSlides(name: String) {
        running()
        val score = compose.onNodeWithText("12340 pts").getUnclippedBoundsInRoot()
        val clock = compose.onNodeWithText("1:42 \u2191").getUnclippedBoundsInRoot()
        assertTrue("the score $score is under the clock $clock", score.top >= clock.bottom && score.right == clock.right)
        compose.onNodeWithText("1x").assertDoesNotExist()
        controls = controls.copy(multiplier = 4)
        compose.waitForIdle()
        assertEquals("the multiplier moves nothing", score, compose.onNodeWithText("12340 pts").getUnclippedBoundsInRoot())
        compose.mainClock.autoAdvance = false
        controls = controls.copy(popup = groove)
        val tops =
            (1..12).mapNotNull {
                compose.mainClock.advanceTimeByFrame()
                milestoneTop()
            }
        assertEquals("it only moves down", tops.sorted(), tops)
        assertTrue("it slides, step by step: $tops", tops.distinct().size > 5)
        draw("$name-sliding")
        compose.mainClock.advanceTimeBy(500)
        val card = compose.onNodeWithText("60 on tempo").getUnclippedBoundsInRoot()
        val screen = compose.onRoot().getUnclippedBoundsInRoot()
        val multiplier = compose.onNodeWithText("4x").getUnclippedBoundsInRoot()
        assertTrue("$multiplier under $score", multiplier.top >= score.bottom && multiplier.right <= screen.right)
        assertTrue("$card under $multiplier", card.top >= multiplier.bottom)
        assertTrue("$card on $screen", card.bottom <= screen.bottom && card.left >= screen.left && card.right <= screen.right)
        assertEquals(score, compose.onNodeWithText("12340 pts").getUnclippedBoundsInRoot())
        draw("$name-milestone")
        controls = controls.copy(popup = null)
        compose.mainClock.advanceTimeBy(140)
        compose.onNodeWithText("60 on tempo").assertExists() // on its way up
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("60 on tempo").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = COVER)
    fun aMilestoneSlidesOutUnderTheScoreOnThePicture() {
        show { RoundOverlay(controls, true, 1f, Modifier.width(690.dp).fillMaxHeight().background(Color(0xFFE8E8E4))) }
        assertMilestoneSlides("cover")
    }

    @Test
    @Config(qualifiers = COVER)
    fun fadedZerosShowWhereTheClockAndScoreWillBe() {
        lateinit var zeros: LayoutCoordinates
        show {
            Box(Modifier.fillMaxSize().background(Color(0xFFE8E8E4))) {
                RoundStatsPlaceholder(controls, 48f, Modifier.align(Alignment.TopEnd).onGloballyPositioned { zeros = it })
                if (controls.round.phase == RoundPhase.RUNNING) RoundStats(controls, 48f, Modifier.align(Alignment.TopEnd))
            }
        }
        compose.waitForIdle()
        draw("placeholder")
        val area = zeros.boundsInRoot()
        compose.onNodeWithText("00000 pts").assertDoesNotExist() // not for TalkBack
        val summary = controls.summary.copy(totalScore = 8_888)
        controls = controls.copy(summary = summary, round = controls.round.copy(phase = RoundPhase.RUNNING, clockSec = 48, timed = true))
        for (text in listOf("0:48", "8888 pts")) {
            val b = compose.onNodeWithText(text, substring = true).fetchSemanticsNode().boundsInRoot
            assertTrue("$text at $b is in $area", b.left >= area.left - 2 && b.bottom <= area.bottom + 2)
        }
    }

    @Test
    @Config(qualifiers = INNER)
    fun aMilestoneFitsUnderTheScoreAtTheLargestTextSize() {
        showPanel(TextSize.HUGE.scale)
        assertMilestoneSlides("inner-huge")
    }

    @Test
    @Config(qualifiers = "w300dp-h80dp-420dpi")
    fun theBallsIconShowsAsManyBallsAsAreSet() {
        for (n in BALL_COUNTS) assertEquals("$n balls", ControlIcons.balls(n).name)
        show {
            Row(
                Modifier.background(Color.Black),
            ) { for (n in BALL_COUNTS) Icon(ControlIcons.balls(n), null, Modifier.size(80.dp), Color.White) }
        }
        draw("balls")
    }

    /** Android 14 and newer enlarge small text more than large text, so sizes do not scale in step. */
    @Test
    fun aMilestoneKeepsItsLastWordAtLargeSystemFonts() {
        running()
        controls = controls.copy(popup = ArcadePopup(ArcadeKind.GROOVE, "", 60))
        var widthDp by mutableStateOf(0)
        var scale by mutableStateOf(1f)
        show {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                Box(Modifier.width(widthDp.dp).fillMaxHeight()) { RoundStats(controls, 48f) }
            }
        }
        for (w in listOf(200, 300, 400)) {
            for (fontScale in listOf(1f, 1.3f, 1.5f, 2f)) {
                widthDp = w
                scale = fontScale
                compose.waitForIdle()
                val layouts = mutableListOf<TextLayoutResult>()
                val node = compose.onNodeWithText("60 on tempo", useUnmergedTree = true).fetchSemanticsNode()
                node.config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
                val shown = "60 on tempo".take(layouts.single().getLineEnd(0, visibleEnd = true))
                assertEquals("$w dp wide, font scale $fontScale", "60 on tempo", shown)
            }
        }
    }

    @Test
    fun milestonesSayWhatTheyCount() {
        assertEquals("10 throws", milestoneText(ArcadePopup(ArcadeKind.TOSSES, "", 10)))
        assertEquals("35 on tempo", milestoneText(ArcadePopup(ArcadeKind.GROOVE, "", 35)))
        assertEquals("4x points", milestoneText(ArcadePopup(ArcadeKind.STREAK, "", 4)))
    }

    @Test
    @Config(qualifiers = SPLIT)
    fun startIsInReachInANarrowWindow() {
        showPanel()
        val screen = compose.onRoot().getUnclippedBoundsInRoot()
        val start = compose.onNodeWithContentDescription("Start").getUnclippedBoundsInRoot()
        assertTrue("$start", start.right <= screen.right && start.bottom <= screen.bottom)
        draw("split")
    }

    @Test
    @Config(qualifiers = COVER)
    fun aTapBesideTheSettingsClosesThemAndOneOnThemDoesNot() {
        var open by mutableStateOf(true)
        show { if (open) SidePanel("Settings", { open = false }) { Text("A row") } }
        compose.onNodeWithText("A row").performTouchInput { click() }
        compose.waitForIdle()
        assertTrue(open)
        compose.onRoot().performTouchInput { click(centerRight.copy(x = right - 40f)) }
        compose.waitForIdle()
        assertFalse(open)
    }
}
