package dev.jtrack.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import dev.jtrack.app.pipeline.LiveGame
import dev.jtrack.app.ui.RoundStats
import dev.jtrack.core.game.ArcadeKind
import dev.jtrack.core.game.ArcadePopup
import dev.jtrack.core.game.RoundPhase
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

/** The round's numbers as the device's own graphics draw them. */
class MilestoneTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aMilestoneIsMintWithADarkRimOnALightPicture() {
        val idle = LiveGame().also { it.onFrame(1, 1280, 720) }.snapshot().controls()
        val popup = ArcadePopup(ArcadeKind.GROOVE, "", 60)
        val g = idle.copy(round = idle.round.copy(phase = RoundPhase.RUNNING, clockSec = 42), popup = popup)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            Box(
                Modifier
                    .width(300.dp)
                    .fillMaxHeight()
                    .background(Color(0xFFF4F4F0))
                    .testTag("picture"),
            ) { RoundStats(g, 48f) }
        }
        compose.mainClock.advanceTimeBy(1000)
        val at = compose.onNodeWithText("60 on tempo").fetchSemanticsNode().boundsInRoot
        val image = compose.onNodeWithTag("picture").captureToImage()
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null)
        File(dir, "milestone.png").outputStream().use {
            image.asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
        val pixels = image.toPixelMap()
        var dark = 0
        var mint = 0
        var all = 0
        for (y in at.top.toInt() until at.bottom.toInt()) {
            for (x in at.left.toInt() until at.right.toInt()) {
                all++
                val color = pixels[x, y]
                if (color.luminance() < 0.05f) dark++
                if (color.red < 0.2f && color.green > 0.75f) mint++
            }
        }
        assertTrue("$dark dark of $all", dark > all / 25) // a thin rim
        assertTrue("$mint mint of $all", mint > all / 10)
    }
}
