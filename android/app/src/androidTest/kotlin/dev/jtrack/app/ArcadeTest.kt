package dev.jtrack.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.jtrack.app.audio.Tones
import dev.jtrack.core.game.ArcadeKind
import dev.jtrack.core.game.ArcadePopup
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The arcade popups on a device: the pack's files are in the app and play. */
@RunWith(AndroidJUnit4::class)
class ArcadeTest {
    @Test
    fun theSoundPackFilesAreInTheAppAndPlayWithoutTrouble() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val popups =
            listOf(ArcadeKind.TOSSES to 10, ArcadeKind.STREAK to 2, ArcadeKind.STREAK to 4, ArcadeKind.GROOVE to 10)
                .map { (kind, count) -> ArcadePopup(kind, "", count) }
        for (name in popups.map { it.sound } + "misses") {
            assertTrue(name, context.assets.open("sounds/$name.wav").use { it.available() > 0 })
        }
        val tones = Tones(context.assets)
        popups.forEach { tones.popup(it) }
        tones.miss()
    }
}
