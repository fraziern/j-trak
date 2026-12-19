package dev.jtrack.core.track

import dev.jtrack.core.synth.seededRandom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A flight at 60 fps with Gaussian-ish noise. */
private fun flight(
    g: Double,
    durationSec: Double = 0.5,
    noisePx: Double = 0.0,
    seed: Int = 1,
    fps: Double = 60.0,
): List<FlightSample> {
    val rand = seededRandom(seed)
    val out = mutableListOf<FlightSample>()
    var i = 0
    while (i <= durationSec * fps) {
        val tau = i / fps
        val noise = noisePx * (rand() + rand() + rand() - 1.5) * 2
        out.add(FlightSample(10 + i / fps, 500 - 1800 * tau + 0.5 * g * tau * tau + noise))
        i++
    }
    return out
}

class GravityEstimateTest {
    @Test
    fun `recovers g exactly from a clean parabola`() {
        val fit = fitGravity(flight(10_800.0))
        assertNotNull(fit)
        assertEquals(10_800.0, fit!!.gPxPerS2, 1e-3)
        assertTrue(fit.rmsPx < 1e-6)
    }

    @Test
    fun `does not depend on the order of the samples`() {
        val fit = fitGravity(flight(7000.0).reversed())
        assertEquals(7000.0, fit!!.gPxPerS2, 1e-3)
    }

    @Test
    fun `is within 10 percent for one noisy flight`() {
        val fit = fitGravity(flight(10_800.0, noisePx = 2.0), GravityFitOptions(maxRmsPx = 6.0))
        assertTrue(Math.abs(fit!!.gPxPerS2 / 10_800 - 1) < 0.1)
    }

    @Test
    fun `refuses a flight with too few samples or too short a span`() {
        assertNull(fitGravity(flight(10_800.0).take(5)))
        assertNull(fitGravity(flight(10_800.0, durationSec = 0.15)))
    }

    @Test
    fun `refuses a ball that is not falling, and a poor fit`() {
        assertNull(fitGravity(flight(-5000.0)))
        val glued =
            (flight(10_800.0, durationSec = 0.25) + flight(10_800.0, durationSec = 0.25))
                .mapIndexed { i, s -> FlightSample(10 + i / 60.0, s.yPx) }
        assertNull(fitGravity(glued))
    }

    @Test
    fun `refuses non-finite samples`() {
        val bad = flight(10_800.0).toMutableList()
        bad[3] = FlightSample(10.05, Double.NaN)
        assertNull(fitGravity(bad))
    }

    @Test
    fun `keeps the starting value until it has enough fits`() {
        val e = GravityEstimator(2400.0, GravityEstimatorOptions(minFits = 5))
        repeat(4) { e.add(10_000.0) }
        assertEquals(2400.0, e.gPxPerS2, 0.0)
        e.add(10_000.0)
        assertEquals(10_000.0, e.gPxPerS2, 0.0)
    }

    @Test
    fun `takes the median so a few wild fits do not move it`() {
        val e = GravityEstimator(2400.0, GravityEstimatorOptions(minFits = 5))
        for (g in listOf(10_000.0, 10_200.0, 9800.0, 10_100.0, 9900.0)) e.add(g)
        for (g in listOf(20_000.0, 30_000.0, 4000.0)) e.add(g)
        assertTrue(Math.abs(e.gPxPerS2 / 10_000 - 1) < 0.03)
    }

    @Test
    fun `throws out a fit far from a settled estimate but not early on`() {
        val e = GravityEstimator(2400.0, GravityEstimatorOptions(minFits = 3))
        assertTrue(e.add(10_000.0))
        e.add(10_000.0)
        e.add(10_000.0)
        assertFalse(e.add(50_000.0))
        assertFalse(e.add(1000.0))
        assertFalse(e.add(Double.NaN))
        assertFalse(e.add(-3.0))
    }

    @Test
    fun `forgets old fits past the window so it follows a change`() {
        val e = GravityEstimator(10_000.0, GravityEstimatorOptions(minFits = 3, window = 9, maxRatio = 3.0))
        repeat(9) { e.add(10_000.0) }
        repeat(9) { e.add(14_000.0) }
        assertEquals(14_000.0, e.gPxPerS2, 0.0)
        assertEquals(9, e.fitCount)
    }

    @Test
    fun `recovers when the first fits were wrong`() {
        val e = GravityEstimator(10_000.0, GravityEstimatorOptions(minFits = 5, reseedAfter = 10))
        repeat(5) { e.add(3500.0) }
        assertEquals(3500.0, e.gPxPerS2, 0.0)
        repeat(9) { assertFalse(e.add(11_000.0)) }
        e.add(11_000.0)
        repeat(6) { e.add(11_000.0) }
        assertEquals(11_000.0, e.gPxPerS2, 0.0)
    }

    @Test
    fun `does not believe a fit far from the starting value`() {
        val e = GravityEstimator(10_000.0, GravityEstimatorOptions(maxStartRatio = 5.0))
        assertFalse(e.add(1900.0))
        assertFalse(e.add(51_000.0))
        assertTrue(e.add(2100.0))
    }

    @Test
    fun `goes back to the starting value on reset`() {
        val e = GravityEstimator(10_000.0, GravityEstimatorOptions(minFits = 3))
        repeat(5) { e.add(6000.0) }
        assertEquals(6000.0, e.gPxPerS2, 0.0)
        e.reset()
        assertEquals(10_000.0, e.gPxPerS2, 0.0)
        assertEquals(0, e.fitCount)
    }

    @Test
    fun `validates its arguments`() {
        assertThrows { GravityEstimator(0.0) }
        assertThrows { GravityEstimator(2400.0, GravityEstimatorOptions(window = 0)) }
        assertThrows { GravityEstimator(2400.0, GravityEstimatorOptions(maxRatio = 1.0)) }
    }

    private fun assertThrows(block: () -> Unit) {
        try {
            block()
        } catch (_: IllegalArgumentException) {
            return
        }
        throw AssertionError("expected IllegalArgumentException")
    }
}
