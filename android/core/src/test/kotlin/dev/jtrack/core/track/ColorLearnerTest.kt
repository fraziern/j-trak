package dev.jtrack.core.track

import dev.jtrack.core.detect.ColorSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun sample(
    hueDeg: Double,
    saturation: Double = 0.8,
    value: Double = 0.9,
    pixels: Int = 40,
) = ColorSample(hueDeg, saturation, value, pixels)

class ColorLearnerTest {
    @Test
    fun `starts empty and converges to the average with hue wrapping through 0`() {
        val learner = ColorLearner()
        assertNull(learner.signature)
        for (h in listOf(350.0, 10.0, 355.0, 5.0, 0.0)) learner.add(sample(h, pixels = 50))
        assertTrue(hueDistanceDeg(learner.signature!!.hueDeg, 0.0) < 5)
        assertEquals(5, learner.samples)
        assertEquals(0.8, learner.signature!!.saturation, 1e-6)
    }

    @Test
    fun `forgets slowly so late samples move the hue only a little each`() {
        val learner = ColorLearner(0.1)
        repeat(50) { learner.add(sample(0.0, 1.0, 1.0, 50)) }
        learner.add(sample(50.0, 1.0, 1.0, 50))
        val hue = learner.signature!!.hueDeg
        assertTrue(hue > 2)
        assertTrue(hue < 20)
    }

    @Test
    fun `skips a sample far from the average once settled and sums the pixels`() {
        val learner = ColorLearner()
        repeat(6) { assertTrue(learner.add(sample(10.0))) }
        assertFalse(learner.add(sample(200.0)))
        assertEquals(6, learner.samples)
        assertEquals(240, learner.signature!!.pixels)
        assertTrue(hueDistanceDeg(learner.signature!!.hueDeg, 10.0) < 1)
    }

    @Test
    fun `starts over when the new color keeps coming`() {
        val learner = ColorLearner()
        repeat(6) { learner.add(sample(10.0)) }
        repeat(14) { assertFalse(learner.add(sample(200.0))) }
        assertTrue(learner.add(sample(200.0)))
        assertTrue(hueDistanceDeg(learner.signature!!.hueDeg, 200.0) < 1)
        assertEquals(1, learner.samples)
    }
}
