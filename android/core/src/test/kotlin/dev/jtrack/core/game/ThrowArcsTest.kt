package dev.jtrack.core.game

import dev.jtrack.core.synth.seededRandom
import dev.jtrack.core.track.Peak
import dev.jtrack.core.track.TrailPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Translated from `src/game/throwArcs.test.ts`. */
class ThrowArcsTest {
    private val g = 2400.0
    private val fps = 60.0
    private val options = ArcOptions(ballSizePx = 50.0)

    private class Throw(
        val trail: List<TrailPoint>,
        val peak: Peak,
    )

    /** One throw: at rest in a hand until [launchSec], then a parabola with its apex [apexAfterSec] later. */
    private fun throwTrail(
        x0: Double = 700.0,
        y0: Double = 800.0,
        vx: Double = 300.0,
        apexAfter: Double = 0.4,
        launch: Double = 0.3,
        noisePx: Double = 0.0,
        seed: Int = 1,
    ): Throw {
        val until = launch + apexAfter + 0.05
        val rand = seededRandom(seed)

        fun noise() = noisePx * (rand() - 0.5) * 2
        val trail = ArrayList<TrailPoint>()
        var i = 0
        while (i / fps <= until) {
            val t = i / fps
            val dt = maxOf(0.0, t - launch)
            val x = x0 + vx * dt + noise()
            val y = y0 - g * apexAfter * dt + 0.5 * g * dt * dt + noise()
            trail.add(TrailPoint(t, x, y))
            i++
        }
        val tApex = launch + apexAfter
        val peak =
            Peak(1, 1, tApex, x0 + vx * apexAfter, y0 - 0.5 * g * apexAfter * apexAfter, tApex + 0.03, 1.0, 20)
        return Throw(trail, peak)
    }

    private fun near(
        expected: Double,
        actual: Double,
        tol: Double,
    ) = assertTrue("expected $expected, got $actual", abs(expected - actual) <= tol)

    @Test
    fun `runs from the launch to the mirror of it about the apex along the real path`() {
        val (trail, peak) = throwTrail().let { it.trail to it.peak }
        val arc = requireNotNull(buildArc(peak, trail, g, options))
        assertTrue(arc.startSec > 0.3 - 3 / fps)
        assertTrue(arc.startSec <= 0.3 + 1 / fps)
        near(2 * peak.tSec - arc.startSec, arc.endSec, 1e-9)
        val first = arc.points.first()
        val last = arc.points.last()
        near(800.0, first.yPx, 5.0)
        near(first.yPx, last.yPx, 1e-6)
        near(700 + 300 * 0.8, last.xPx, 5.0)
        val top = arc.points.minOf { it.yPx }
        assertTrue(top >= peak.yPx - 1e-6)
        assertTrue(top < peak.yPx + 15)
    }

    @Test
    fun `follows the throw with 2 px of noise`() {
        val t = throwTrail(noisePx = 2.0, seed = 7)
        val arc = requireNotNull(buildArc(t.peak, t.trail, g, options))
        assertEquals(24, arc.points.size)
    }

    @Test
    fun `is left to right when the ball moves right and right to left when it moves left`() {
        val right = throwTrail(x0 = 700.0, vx = 300.0)
        val left = throwTrail(x0 = 1200.0, vx = -300.0)
        assertEquals(ArcDirection.LTR, buildArc(right.peak, right.trail, g, options)?.direction)
        assertEquals(ArcDirection.RTL, buildArc(left.peak, left.trail, g, options)?.direction)
    }

    @Test
    fun `goes by the way it travels not by which side of the picture it is on`() {
        val t = throwTrail(x0 = 1500.0, vx = -400.0)
        assertEquals(ArcDirection.RTL, buildArc(t.peak, t.trail, g, options)?.direction)
    }

    @Test
    fun `flips the direction for a mirrored display`() {
        assertEquals(ArcDirection.LTR, screenDirection(ArcDirection.LTR, false))
        assertEquals(ArcDirection.RTL, screenDirection(ArcDirection.LTR, true))
        assertEquals(ArcDirection.LTR, screenDirection(ArcDirection.RTL, true))
        assertEquals(ArcDirection.RTL, screenDirection(ArcDirection.RTL, false))
    }

    @Test
    fun `refuses a ball not seen rising, too few points and bad gravity`() {
        val (trail, peak) = throwTrail().let { it.trail to it.peak }
        assertNull(buildArc(peak, trail.filter { it.tSec >= peak.tSec }, g, options))
        assertNull(buildArc(peak, trail.takeLast(3), g, options))
        assertNull(buildArc(peak, trail, 0.0, options))
        assertNull(buildArc(peak, emptyList(), g, options))
    }

    @Test
    fun `ignores a ball resting in a hand`() {
        val rest = List(40) { TrailPoint(0.3 + it / fps, 700.0, 800.0) }
        assertNull(buildArc(throwTrail().peak, rest, g, options))
    }

    private fun arcOf(tSec: Double) =
        Arc(
            Peak(1, 1, tSec, 500.0, 300.0, tSec, 1.0, 10),
            ArcDirection.LTR,
            listOf(Pt(0.0, 0.0)),
            tSec - 0.3,
            tSec + 0.3,
        )

    @Test
    fun `store shows only counted arcs oldest first and clears`() {
        val store = ArcStore()
        store.add(arcOf(1.0), true)
        store.add(arcOf(2.0), false)
        store.add(arcOf(3.0), true)
        assertEquals(listOf(1.0, 3.0), store.visible(3.1).map { it.arc.peak.tSec })
        assertEquals(listOf(1.0, 3.0), store.counted().map { it.peak.tSec })
        store.clear()
        assertEquals(0, store.visible(10.0).size)
        assertEquals(0, store.size)
    }

    @Test
    fun `store is fully visible in flight then fades out after the catch`() {
        val store = ArcStore()
        store.add(arcOf(10.0), true)
        assertEquals(1.0, store.visible(10.1)[0].alpha, 0.0)
        assertEquals(1.0, store.visible(10.3)[0].alpha, 0.0)
        near(0.5, store.visible(12.3, 4.0)[0].alpha, 1e-9)
        assertEquals(0, store.visible(14.3, 4.0).size)
        assertEquals(0, store.visible(20.0, 4.0).size)
        assertEquals(1, store.counted().size)
    }

    @Test
    fun `store does not show an arc from a later time`() {
        val store = ArcStore()
        store.add(arcOf(30.0), true)
        assertEquals(0, store.visible(2.0).size)
    }

    @Test
    fun `store adds or removes an arc when the throw is scored again`() {
        val store = ArcStore()
        val low = arcOf(1.0)
        val counted = arcOf(2.0)
        store.add(low, false)
        store.add(counted, true)
        store.setCounted(low.peak, true)
        store.setCounted(counted.peak, false)
        assertEquals(listOf(1.0), store.counted().map { it.peak.tSec })
        store.setCounted(arcOf(9.0).peak, true)
        assertEquals(1, store.counted().size)
    }

    @Test
    fun `store keeps the newest maxArcs arcs`() {
        val store = ArcStore(3)
        for (i in 1..20) store.add(arcOf(i.toDouble()), true)
        assertEquals(listOf(18.0, 19.0, 20.0), store.counted().map { it.peak.tSec })
        assertEquals(3, store.size)
        assertThrows(IllegalArgumentException::class.java) { ArcStore(0) }
    }
}
