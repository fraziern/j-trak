package dev.jtrack.app.ui

import android.app.Application
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.jtrack.app.pipeline.ShownRound
import dev.jtrack.app.ui.dashboard.RoundDashboard
import dev.jtrack.core.game.parseExport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** On the dashboard, the points count up from 0 as the dots come in, once. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w960dp-h411dp-420dpi")
class DashboardTallyTest {
    @get:Rule
    val compose = createComposeRule()

    private val round = parseExport(File("../golden/history-export.json").readText()).first { it.detail != null }

    private fun points(): Int {
        val node = compose.onNode(hasText(" hits", substring = true) and hasText(" points · ", substring = true))
        val text =
            node
                .fetchSemanticsNode()
                .config
                .getOrNull(SemanticsProperties.Text)!!
                .first()
                .text
        return text.substringBefore(' ').toInt()
    }

    private fun open() {
        compose.mainClock.autoAdvance = false
        compose.setContent { RoundDashboard(ShownRound(round, emptyList()), null, 1f, {}, Modifier.fillMaxSize()) }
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
        assertEquals(tab, compose.onNodeWithText("Picture").getUnclippedBoundsInRoot())
    }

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
