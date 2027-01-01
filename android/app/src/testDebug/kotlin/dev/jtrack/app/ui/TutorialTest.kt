package dev.jtrack.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import dev.jtrack.app.pipeline.EditMode
import dev.jtrack.app.pipeline.LiveGame
import dev.jtrack.app.settings.TextSize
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

private const val COVER_SCREEN = "w960dp-h411dp-420dpi"

/** The tutorial's hint and its marks on the picture. Each step is also drawn to `build/tutorial/`, to look at. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class TutorialTest {
    @get:Rule
    val compose = createComposeRule()

    private val game = LiveGame().also { it.onFrame(1, 1280, 720) }
    private lateinit var root: View
    private var propped = false
    private var skipped = false

    /** The cover screen at [step], with a light wall for a picture and the targets at [centers] (shares of its size). */
    private fun show(
        step: WizardStep,
        editing: Boolean = false,
        textScale: Float = 1f,
        centers: List<Offset> = listOf(Offset(0.42f, 0.3f), Offset(0.58f, 0.3f)),
    ) {
        if (editing) game.setEditMode(EditMode.TARGETS)
        val g = game.snapshot().controls()
        compose.setContent {
            root = LocalView.current
            val buttons = remember { mutableStateMapOf<WizardStep, Rect>() }
            var hintAt by remember { mutableStateOf(Rect.Zero) }
            val measurer = rememberTextMeasurer()
            JTrakTheme {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    Row(Modifier.fillMaxSize()) {
                        SetupBar(game, g, {}, {})
                        Box(Modifier.weight(1f).fillMaxHeight().background(Color(0xFFD8D4CC))) {
                            Canvas(Modifier.fillMaxSize()) {
                                val radius = (centers[1].x - centers[0].x) / 2 * size.width
                                val (l, r) = centers.map { ScreenCircle(Offset(it.x * size.width, it.y * size.height), radius) }
                                if (step == WizardStep.SUGGEST) drawSuggestion(listOf(l, r))
                                if (editing) {
                                    for (c in listOf(l, r)) drawCircle(Color(0x5500E0A0), c.radiusPx, c.center)
                                    drawHandles(
                                        l,
                                        r,
                                        TutorialMarks(true, textScale, measurer) { listOf(hintAt, statsPlace(size, this, textScale)) },
                                    )
                                }
                            }
                            RoundOverlay(g, true, textScale, Modifier.fillMaxSize())
                            Tutorial(
                                game,
                                step,
                                editing,
                                2,
                                textScale,
                                { propped = true },
                                { skipped = true },
                                Modifier.align(Alignment.BottomCenter).padding(12.dp).onGloballyPositioned { hintAt = it.boundsInParent() },
                            )
                        }
                        PlayBar(game, g) { s, at -> buttons[s] = at }
                    }
                    buttons[step]?.let {
                        val start = step == WizardStep.START
                        ButtonPointer(it, if (start) START_CORNER else CONTROL_CORNER, if (start) 4.dp else 0.dp)
                    }
                }
            }
        }
    }

    private fun draw(name: String) {
        val file = File("build/tutorial/$name.png").also { it.parentFile?.mkdirs() }
        // The line around a button never stops fading, so the clock is not waited for.
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(100)
        val picture = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { root.draw(android.graphics.Canvas(picture)) }
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    @Config(qualifiers = COVER_SCREEN)
    fun theFirstStepHasReadyAndSkip() {
        show(WizardStep.PROP)
        compose.onNodeWithContentDescription("step 1 of 5", substring = true).assertExists()
        for (button in listOf(compose.onNodeWithText("Ready"), compose.onNodeWithContentDescription("Skip tutorial"))) {
            button.assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        }
        assertTrue(propped && skipped)
        draw("1-prop")
    }

    @Test
    @Config(qualifiers = COVER_SCREEN)
    fun theThrowsAreCounted() {
        show(WizardStep.THROW)
        compose.onNodeWithContentDescription("2 of 4 throws", substring = true).assertExists()
        compose.onNodeWithContentDescription("Start with 3 balls", substring = true).assertExists()
        draw("2-throw")
    }

    @Test
    @Config(qualifiers = COVER_SCREEN)
    fun drawsTheSuggestStep() {
        show(WizardStep.SUGGEST)
        draw("3-suggest")
    }

    @Test
    @Config(qualifiers = COVER_SCREEN)
    fun drawsTheAdjustStepBeforeEditing() {
        show(WizardStep.ADJUST)
        compose.onNodeWithContentDescription("step 4 of 5. Tap Edit targets. Then drag", substring = true).assertExists()
        draw("4-adjust")
    }

    @Test
    @Config(qualifiers = COVER_SCREEN)
    fun drawsTheDragsWhileEditing() {
        show(WizardStep.ADJUST, editing = true)
        compose.onNodeWithContentDescription("step 4 of 5. Drag a circle to move it", substring = true).assertExists()
        draw("4-adjust-editing")
    }

    @Test
    @Config(qualifiers = COVER_SCREEN)
    fun drawsTheDragsOnLargeTargets() {
        show(WizardStep.ADJUST, editing = true, centers = listOf(Offset(0.34f, 0.42f), Offset(0.66f, 0.42f)))
        draw("4-adjust-large")
    }

    @Test
    @Config(qualifiers = COVER_SCREEN)
    fun drawsTheDragsWithTheLargestText() {
        show(WizardStep.ADJUST, editing = true, textScale = TextSize.HUGE.scale)
        draw("4-adjust-huge-text")
    }

    @Test
    @Config(qualifiers = COVER_SCREEN)
    fun drawsTheStartStep() {
        show(WizardStep.START)
        draw("5-start")
    }

    @Test
    @Config(qualifiers = "w300dp-h300dp-420dpi")
    fun theHintFitsASplitScreen() {
        compose.setContent {
            root = LocalView.current
            Box(Modifier.fillMaxSize().padding(12.dp)) {
                Tutorial(game, WizardStep.PROP, false, 0, TextSize.HUGE.scale, {}, {}, Modifier.align(Alignment.BottomCenter))
            }
        }
        val screen = compose.onRoot().getUnclippedBoundsInRoot()
        val buttons = compose.onAllNodes(hasClickAction())
        assertEquals(2, buttons.fetchSemanticsNodes().size)
        for (i in 0..1) {
            val at = buttons[i].getUnclippedBoundsInRoot()
            assertTrue("$at on $screen", at.left >= screen.left && at.right <= screen.right && at.bottom <= screen.bottom)
        }
        draw("1-prop-split")
    }

    private val screen = Rect(8f, 8f, 677f, 403f)
    private val hint = Rect(200f, 335f, 485f, 399f)
    private val clock = Rect(425f, 0f, 685f, 105f)

    private fun layOut(
        left: Offset,
        right: Offset,
        radius: Float,
        textScale: Float = 1f,
    ) = layOutHandles(
        ScreenCircle(left, radius),
        ScreenCircle(right, radius),
        Size(98f, 20f) * textScale,
        Size(106f, 40f) * textScale,
        Size(200f, 20f) * textScale,
        screen,
        listOf(hint, clock),
        arrowPx = 14f,
        gapPx = 8f,
    )

    /** Small, large, high, low and to one side: the labels stay on the picture, clear of the hint, the clock and each other. */
    @Test
    fun theDragLabelsKeepClearOfEachOther() {
        for ((left, right, radius) in listOf(
            Triple(Offset(285f, 125f), Offset(400f, 125f), 57f),
            Triple(Offset(240f, 170f), Offset(440f, 170f), 100f),
            Triple(Offset(285f, 60f), Offset(400f, 60f), 40f),
            Triple(Offset(285f, 260f), Offset(400f, 260f), 57f),
            Triple(Offset(60f, 180f), Offset(150f, 180f), 45f),
            Triple(Offset(530f, 200f), Offset(620f, 200f), 45f),
        )) {
            val at = layOut(left, right, radius)
            assertTrue("$left $right", at.fits)
            val texts = listOf(at.move.text, at.resize.text, at.both.text)
            for ((i, t) in texts.withIndex()) {
                val where = "label $i at $t, targets $left $right"
                assertTrue(where, t.left >= screen.left && t.top >= screen.top && t.right <= screen.right && t.bottom <= screen.bottom)
                for (other in texts - t + listOf(hint, clock)) assertFalse("$where covers $other", t.overlaps(other))
            }
            // Where the arrows of the outside drag are, a drag does move both.
            for (c in listOf(left, right)) assertTrue((at.both.arrows - c).getDistance() > radius + 14f)
        }
    }

    /** The drawing takes a smaller text size then. */
    @Test
    fun saysWhenLargeLabelsHaveNoRoom() {
        assertFalse(layOut(Offset(285f, 125f), Offset(400f, 125f), 57f, textScale = 3f).fits)
    }

    @Test
    fun theMoveLabelIsInACircleThatHasRoom() {
        val at = layOut(Offset(240f, 170f), Offset(440f, 170f), 100f).move
        assertTrue((at.text.center - Offset(240f, 170f)).getDistance() < 100f)
    }
}
