package dev.jtrack.core.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Translated from `src/game/trailShape.test.ts`. */
class TrailShapeTest {
    private fun eq(
        expected: Any?,
        actual: Any?,
    ) = org.junit.Assert.assertEquals(expected, actual)

    /** A ball moving right at 1000 px/s, a sample every 10 ms. */
    private fun line(n: Int): MutableList<TrailSample> = MutableList(n) { i -> TrailSample(i * 0.01, i * 10.0, 100.0) }

    private fun near(
        expected: Double,
        actual: Double,
        tol: Double = 1e-5,
    ) = assertTrue("expected \$expected, got \$actual", abs(expected - actual) <= tol)

    @Test
    fun `offers off and the web's looks but Comet and Psychedelic`() {
        eq(listOf(0, 2, 3, 4), TrailStyle.entries.map { it.value })
        eq(TrailStyle.BALL_COLOR, DEFAULT_TRAIL_STYLE)
        assertNull(TrailStyle.fromValue(1.0))
        assertNull(TrailStyle.fromValue(5.0))
        assertNull(TrailStyle.fromValue(6.0))
        assertNull(TrailStyle.fromValue(null))
        eq(TrailStyle.NEON, TrailStyle.fromValue(4.0))
    }

    @Test
    fun `trailPath keeps only the window and ends the gap behind the ball`() {
        val path = trailPath(line(100), 0.3, 25.0)
        near(690.0, path.first().xPx, 0.5)
        near(965.0, path.last().xPx)
        near(0.965, path.last().tSec)
    }

    @Test
    fun `trailPath is empty when the path is shorter than the gap`() {
        eq(emptyList<Any>(), trailPath(line(3), 0.3, 50.0))
        eq(emptyList<Any>(), trailPath(emptyList(), 0.3, 10.0))
    }

    @Test
    fun `trailPath starts at the last restart`() {
        val t = line(20)
        t[10] = TrailSample(0.1, 100.0, 100.0, gap = true)
        val path = trailPath(t, 1.0, 0.0)
        eq(100.0, path.first().xPx)
        eq(10, path.size)
    }

    @Test
    fun `trailPath does not cut when the gap is zero`() {
        eq(10, trailPath(line(10), 1.0, 0.0).size)
    }

    @Test
    fun `trailPath starts at a restart inside the window even when the newest sample is one`() {
        val t = line(30)
        t[29] = TrailSample(0.29, 290.0, 100.0, gap = true)
        eq(emptyList<Any>(), trailPath(t, 1.0, 0.0))
        val u = line(30)
        u[20] = TrailSample(0.2, 200.0, 100.0, gap = true)
        eq(200.0, trailPath(u, 1.0, 0.0).first().xPx)
    }

    @Test
    fun `trailPath copes with repeated samples and a cut on a sample`() {
        val t =
            listOf(
                TrailSample(0.0, 0.0, 0.0),
                TrailSample(0.01, 10.0, 0.0),
                TrailSample(0.01, 10.0, 0.0),
                TrailSample(0.02, 20.0, 0.0),
            )
        val path = trailPath(t, 1.0, 10.0)
        near(10.0, path.last().xPx)
        assertTrue(path.all { it.xPx.isFinite() && it.tSec.isFinite() })
    }

    @Test
    fun `smoothPath passes through the original points`() {
        val pts = listOf(Pt(0.0, 0.0), Pt(10.0, 20.0), Pt(30.0, 25.0), Pt(60.0, 0.0))
        val out = smoothPath(pts, 4)
        eq(3 * 4 + 1, out.size)
        eq(Pt(0.0, 0.0), out[0])
        near(10.0, out[4].xPx)
        near(20.0, out[4].yPx)
        eq(Pt(60.0, 0.0), out[12])
    }

    @Test
    fun `smoothPath leaves a very short path alone`() {
        eq(listOf(Pt(1.0, 2.0)), smoothPath(listOf(Pt(1.0, 2.0))))
        val two = listOf(Pt(0.0, 0.0), Pt(5.0, 5.0))
        eq(two, smoothPath(two))
    }

    @Test
    fun `ribbonEdges tapers from the tail width to the head width`() {
        val pts = List(11) { Pt(it * 10.0, 50.0) }
        val ribbon = ribbonEdges(pts, 0.0, 20.0)
        eq(11, ribbon.left.size)

        fun width(i: Int) = abs(ribbon.left[i].yPx - ribbon.right[i].yPx)
        near(0.0, width(0))
        near(20.0, width(10))
        near(10.0, width(5))
        near(50.0, (ribbon.left[5].yPx + ribbon.right[5].yPx) / 2)
    }

    @Test
    fun `ribbonEdges handles one point and duplicate points without NaN`() {
        eq(1, ribbonEdges(listOf(Pt(3.0, 4.0)), 0.0, 10.0).left.size)
        val dup = ribbonEdges(List(3) { Pt(1.0, 1.0) }, 2.0, 4.0)
        for (p in dup.left + dup.right) assertTrue(p.xPx.isFinite() && p.yPx.isFinite())
    }

    @Test
    fun `resampleByDistance spaces points evenly across corners`() {
        val out = resampleByDistance(listOf(Pt(0.0, 0.0), Pt(25.0, 0.0), Pt(25.0, 30.0)), 10.0)
        val rounded = out.map { Math.round(it.xPx) to Math.round(it.yPx) }
        eq(listOf(0L to 0L, 10L to 0L, 20L to 0L, 25L to 5L, 25L to 15L, 25L to 25L), rounded)
    }

    @Test
    fun `resampleByDistance gives nothing for no points or a bad step`() {
        eq(emptyList<Any>(), resampleByDistance(emptyList(), 5.0))
        eq(emptyList<Any>(), resampleByDistance(listOf(Pt(0.0, 0.0)), 0.0))
    }
}
