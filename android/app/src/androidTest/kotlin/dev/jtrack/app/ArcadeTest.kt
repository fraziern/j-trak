package dev.jtrack.app

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.jtrack.app.audio.Tones
import dev.jtrack.app.ui.drawPopups
import dev.jtrack.core.game.ActivePopup
import dev.jtrack.core.game.ArcadeKind
import dev.jtrack.core.game.ArcadePopup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The arcade popups on a device: the pack's files are in the app and play, and the popups draw. */
@RunWith(AndroidJUnit4::class)
class ArcadeTest {
    @Test
    fun theSoundPackFilesAreInTheAppAndPlayWithoutTrouble() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for (name in listOf("tosses", "streak", "groove", "misses")) {
            assertTrue(name, context.assets.open("sounds/$name.wav").use { it.available() > 0 })
        }
        val tones = Tones(context.assets)
        for (kind in ArcadeKind.entries) tones.popup(kind)
        tones.miss()
    }

    private fun drawn(popups: List<ActivePopup>): Int {
        val image = ImageBitmap(400, 300)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(400f, 300f)) { drawPopups(popups) }
        val pixels = image.toPixelMap()
        var painted = 0
        for (y in 0 until 300) for (x in 0 until 400) if (pixels[x, y].alpha > 0f) painted++
        return painted
    }

    @Test
    fun aPopupDrawsWhileItLivesAndNothingWithout() {
        val popup = ArcadePopup(ArcadeKind.STREAK, "50 IN A ROW! +100", 100)
        assertEquals(0, drawn(emptyList()))
        assertTrue(drawn(listOf(ActivePopup(popup, 0.5, 0.0, 0.0))) > 500)
        assertEquals(0, drawn(listOf(ActivePopup(popup, 1.8, 0.0, 0.0))))
    }
}
