package dev.jtrack.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.util.Base64
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.jtrack.app.pipeline.ShownRound
import dev.jtrack.app.settings.TextSize
import dev.jtrack.app.ui.TutorialHint
import dev.jtrack.app.ui.WizardStep
import dev.jtrack.app.ui.dashboard.RoundDashboard
import dev.jtrack.core.game.Arc
import dev.jtrack.core.game.ArcDirection
import dev.jtrack.core.game.Circle
import dev.jtrack.core.game.FinishedRound
import dev.jtrack.core.game.Pt
import dev.jtrack.core.game.RoundThrow
import dev.jtrack.core.game.ScoreMode
import dev.jtrack.core.game.Side
import dev.jtrack.core.game.SideSummary
import dev.jtrack.core.game.StatsSummary
import dev.jtrack.core.game.TargetPair
import dev.jtrack.core.game.storedRound
import dev.jtrack.core.track.Peak
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.sin
import android.graphics.Color as AndroidColor

/** The round dashboard on a device: both cards, the Peaks and Trails switch, and the touch sizes. */
@RunWith(AndroidJUnit4::class)
class DashboardTest {
    @get:Rule
    val compose = createComposeRule()

    private val throws =
        (0 until 36).map { i ->
            val side = if (i % 2 == 0) Side.LEFT else Side.RIGHT
            val x = if (side == Side.LEFT) 420.0 else 860.0
            RoundThrow(
                tSec = 1.0 + i * 1.5,
                segment = 0,
                side = side,
                hit = i % 3 != 0,
                score = if (i % 3 != 0) 60 + i else 0,
                xPx = x + 40 * sin(i * 1.7),
                yPx = 250 + 50 * sin(i * 0.9),
                upRadii = 0.4 * sin(i * 0.9),
                outRadii = 0.5 * sin(i * 1.7),
            )
        }

    private fun arcOf(t: RoundThrow): Arc {
        val dir = if (t.side == Side.LEFT) ArcDirection.LTR else ArcDirection.RTL
        val sign = if (dir == ArcDirection.LTR) 1 else -1
        val points =
            (0..24).map { k ->
                val u =
                    k / 24.0
                Pt(t.xPx - sign * 150 + sign * 300 * u, t.yPx + 700 * (u - 0.5) * (u - 0.5) * 4 - 0.0)
            }
        return Arc(Peak(1, 0, t.tSec, t.xPx, t.yPx, t.tSec, 1.0, 8), dir, points, t.tSec - 0.5, t.tSec + 0.5)
    }

    private fun stillUrl(): String {
        val bmp = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(AndroidColor.rgb(40, 60, 90))
        val paint = Paint().apply { color = AndroidColor.rgb(180, 140, 90) }
        canvas.drawRect(0f, 300f, 640f, 360f, paint)
        val out = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 80, it) }
        return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private fun side(s: Side): SideSummary {
        val own = throws.filter { it.side == s }
        val hits = own.count { it.hit }
        return SideSummary(own.size, hits, own.sumOf { it.score }, hits.toDouble() / own.size)
    }

    private fun shown(withArcs: Boolean = true): ShownRound {
        val hits = throws.count { it.hit }
        val summary =
            StatsSummary(
                scored = throws.size,
                hits = hits,
                misses = throws.size - hits,
                accuracy = hits.toDouble() / throws.size,
                meanScore = throws.sumOf { it.score }.toDouble() / throws.size,
                totalScore = throws.sumOf { it.score },
                streak = 2,
                bestStreak = 5,
                left = side(Side.LEFT),
                right = side(Side.RIGHT),
                heightStdPx = null,
                heightBiasPx = null,
                onTempo = 0,
                fast = 0,
                slow = 0,
            )
        val round =
            FinishedRound(
                throws = throws,
                mode = ScoreMode.POINTS,
                mirrored = true,
                targets = TargetPair(Circle(420.0, 250.0, 90.0), Circle(860.0, 250.0, 90.0)),
                frameWidthPx = 1280.0,
                frameHeightPx = 720.0,
                stillUrl = stillUrl(),
                arcs = if (withArcs) throws.map { arcOf(it) } else emptyList(),
                summary = summary,
                endedAtMs = 2_000_000,
                durationSec = 60.0,
                plannedSec = 60.0,
                footageSec = 59.0,
                ballsSeen = 3,
            )
        return ShownRound(storedRound(round), emptyList())
    }

    /** Half of the cover screen, less the dashboard's own padding, with the largest text. */
    @Test
    fun theTabsAndDoneFitASplitScreen() {
        compose.setContent { RoundDashboard(shown(), null, TextSize.HUGE.scale, {}, Modifier.width(347.dp)) }
        for (label in listOf("Picture", "Numbers", "Charts", "Done")) {
            val at = compose.onAllNodesWithTextCompat(label)[0].assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue("$label is squeezed: $at", at.right - at.left > at.bottom - at.top)
            assertTrue("$label is cut off: $at", at.left >= 0.dp && at.right <= 347.dp)
        }
    }

    @Test
    fun theTutorialFitsASplitScreen() {
        compose.setContent {
            Box(Modifier.width(300.dp)) { TutorialHint(WizardStep.PROP, false, 0, TextSize.HUGE.scale, narrow = true, {}, {}) }
        }
        for (label in listOf("Skip", "Ready")) {
            val at =
                compose
                    .onNode(hasText(label) or hasContentDescription("$label tutorial"))
                    .performScrollTo()
                    .assertIsDisplayed()
                    .getUnclippedBoundsInRoot()
            assertTrue("$label is squeezed: $at", at.right - at.left > at.bottom - at.top)
        }
    }

    @Test
    fun showsThePeaksAndTheNumbersAndClosesWithDone() {
        var closed = false
        compose.setContent { RoundDashboard(shown(), null, 1f, { closed = true }) }
        compose.onNodeWithText("Round over").assertExists()
        compose.onNodeWithText("Peaks", substring = false).assertExists()
        compose.onNodeWithText("Tap a dot for its details").assertExists()
        compose.onNodeWithText("Trails").performClick()
        compose.onNodeWithText("Tap a path for its details").assertExists()
        // The second card (the tab button): the numbers
        compose.onAllNodesWithTextCompat("Numbers")[0].performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Accuracy and score").assertExists()
        compose.onNodeWithText("Consistency (spread, target radii)").assertExists()
        compose.onNodeWithText("No earlier round of this length to compare with.").assertExists()
        compose.onNodeWithText("Done").assertHeightIsAtLeast(48.dp).performClick()
        assertTrue(closed)
    }

    private fun openCharts() {
        compose.onAllNodesWithTextCompat("Charts")[0].performClick()
        compose.waitForIdle()
    }

    @Test
    fun theChartsCardSplitsByDirectionOrSideAndZoomsTheTimeAxis() {
        compose.setContent { RoundDashboard(shown(), null, 1f, {}) }
        openCharts()
        compose.onNodeWithText("Height (+ above target)").assertExists()
        compose.onNodeWithText("Sideways (+ right, \u2212 left)").assertExists()
        compose.onNodeWithText("Tempo (BPM)").assertExists()
        compose.onNodeWithText("Side").performClick()
        compose.onNodeWithText("Left circle").assertExists()
        compose.onNodeWithText("Right circle").assertExists()
        // Zoom with the buttons: Reset is on only while zoomed
        compose.onNodeWithContentDescription("Show the whole round").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Zoom in on the time axis").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithContentDescription("Show the whole round").assertIsEnabled().performClick()
        compose.onNodeWithContentDescription("Show the whole round").assertIsNotEnabled()
        // A pinch on a chart zooms every chart
        compose.onNodeWithContentDescription("Left circle over the round").performTouchInput {
            pinch(
                Offset(width * 0.45f, centerY),
                Offset(width * 0.3f, centerY),
                Offset(width * 0.55f, centerY),
                Offset(width * 0.7f, centerY),
            )
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Show the whole round").assertIsEnabled()
        // A tap on a mark says what it is
        compose.onNodeWithContentDescription("Show the whole round").performClick()
        compose.onNodeWithContentDescription("Left circle over the round").performTouchInput { click(Offset(width * 0.5f, centerY)) }
        compose.waitForIdle()
    }

    @Test
    fun theTrailsSwitchIsOffForARoundWithNoArcs() {
        compose.setContent { RoundDashboard(shown(withArcs = false), null, 1f, {}) }
        compose.onNodeWithText("Trails").assertIsNotEnabled()
        compose.onNodeWithText("Peaks").assertExists()
    }

    @Test
    fun everyTappableIsAtLeast48dp() {
        compose.setContent { RoundDashboard(shown(), "the app left the screen", 1f, {}) }
        compose.onNodeWithText("Ended early: the app left the screen").assertExists()
        for (label in listOf("Done", "Trails")) compose.onNodeWithText(label).assertHeightIsAtLeast(48.dp)
    }

    /** Saves a screenshot of each card for a look by eye (pulled with adb, see docs/android.md). */
    @Test
    fun savesScreenshots() {
        compose.setContent { RoundDashboard(shown(), null, 1f, {}) }
        compose.waitForIdle()
        save("dashboard-peaks", compose.onRoot().captureToImage().asAndroidBitmap())
        compose.onNodeWithText("Trails").performClick()
        compose.waitForIdle()
        save("dashboard-trails", compose.onRoot().captureToImage().asAndroidBitmap())
        compose.onAllNodesWithTextCompat("Numbers")[0].performClick()
        compose.waitForIdle()
        save("dashboard-numbers", compose.onRoot().captureToImage().asAndroidBitmap())
        openCharts()
        save("dashboard-charts", compose.onRoot().captureToImage().asAndroidBitmap())
        compose.onNodeWithContentDescription("Zoom in on the time axis").performClick()
        compose.onNodeWithContentDescription("Zoom in on the time axis").performClick()
        compose.waitForIdle()
        save("dashboard-charts-zoomed", compose.onRoot().captureToImage().asAndroidBitmap())
    }

    private fun save(
        name: String,
        bmp: Bitmap,
    ) {
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null) ?: return
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextCompat(text: String) =
        onAllNodes(
            androidx.compose.ui.test
                .hasText(text) and hasClickAction(),
        )
}
