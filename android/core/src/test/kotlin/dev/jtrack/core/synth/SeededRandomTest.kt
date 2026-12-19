package dev.jtrack.core.synth

import org.junit.Assert.assertEquals
import org.junit.Test

class SeededRandomTest {
    @Test
    fun `matches the web generator bit for bit`() {
        // Values printed by test/synth/cascade.ts's seededRandom (Node).
        val r11 = seededRandom(11)
        assertEquals(0.51158704864792526, r11(), 0.0)
        assertEquals(0.52994640823453665, r11(), 0.0)
        assertEquals(0.60811856412328780, r11(), 0.0)
        assertEquals(0.62707394058816135, seededRandom(1)(), 0.0)
    }

    @Test
    fun `a cascade has the web's shape`() {
        val c = generateCascade(CascadeOptions(durationSec = 10.0))
        assertEquals(601, c.frames.size)
        assertEquals(3, c.frames[0].balls.size)
    }
}
