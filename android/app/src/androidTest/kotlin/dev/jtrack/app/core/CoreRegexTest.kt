package dev.jtrack.app.core

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.jtrack.core.game.parsePattern
import dev.jtrack.core.game.siteswapBalls
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Android's regex engine is not the JVM's: a pattern that the `core` unit tests accept can fail to compile here. */
@RunWith(AndroidJUnit4::class)
class CoreRegexTest {
    @Test
    fun patternNamesAreTidied() {
        assertEquals("Mills Mess", parsePattern("  Mills \t\u00A0\u3000 Mess\n"))
    }

    @Test
    fun siteswapsAreRead() {
        assertEquals(4, siteswapBalls("5 5\u00A02"))
        assertEquals(4, siteswapBalls("(4,4)"))
        assertEquals(4, siteswapBalls("[43]1"))
    }
}
