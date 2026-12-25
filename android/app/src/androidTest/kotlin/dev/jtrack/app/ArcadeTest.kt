package dev.jtrack.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.jtrack.app.audio.Tones
import dev.jtrack.core.game.ArcadeKind
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The arcade popups on a device: the pack's files are in the app and play. */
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
}
