package dev.jtrack.core.track

import dev.jtrack.core.synth.CascadeOptions
import dev.jtrack.core.synth.generateCascade
import dev.jtrack.core.synth.seededRandom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.sqrt

private const val G = 2400.0
private const val RADIUS_PX = 10.0

private fun gaussian(rand: () -> Double): Double = sqrt(-2 * ln(1 - rand())) * cos(2 * PI * rand())

/** Contiguous in-flight runs of one ball: [start, end] inclusive. */
private fun flightRuns(flags: List<Boolean>): List<Pair<Int, Int>> {
    val runs = mutableListOf<Pair<Int, Int>>()
    var start = -1
    flags.forEachIndexed { i, f ->
        if (f && start < 0) start = i
        if ((!f || i == flags.size - 1) && start >= 0) {
            runs.add(Pair(start, if (f) i else i - 1))
            start = -1
        }
    }
    return runs
}

private fun fails(block: () -> Unit): Throwable? =
    try {
        block()
        null
    } catch (e: IllegalArgumentException) {
        e
    } catch (e: IllegalStateException) {
        e
    }

class GravityKalmanTest {
    @Test
    fun `noisy synthetic cascade beats the measurement noise and predicts 3 frames ahead`() {
        val sigma = 2.0
        val fps = 60.0
        val cascade = generateCascade(CascadeOptions(fps = fps, durationSec = 60.0, gPxPerS2 = G))
        val dt = 1 / fps
        val rand = seededRandom(11)
        var sumSq = 0.0
        var sumSqRaw = 0.0
        var n = 0
        var worstAhead = 0.0
        for (id in 0 until 3) {
            val flags = cascade.frames.map { it.balls[id].inFlight }
            for ((a, b) in flightRuns(flags)) {
                val kf = GravityKalman(GravityKalmanOptions(gPxPerS2 = G, measurementSigmaPx = sigma))
                for (i in a..b) {
                    val truth = cascade.frames[i].balls[id]
                    val mx = truth.xPx + sigma * gaussian(rand)
                    val my = truth.yPx + sigma * gaussian(rand)
                    if (i == a) {
                        kf.init(mx, my)
                    } else {
                        kf.predict(dt)
                        kf.update(mx, my)
                    }
                    if (i - a >= 5) {
                        val s = kf.state
                        sumSq += (s.xPx - truth.xPx) * (s.xPx - truth.xPx) + (s.yPx - truth.yPx) * (s.yPx - truth.yPx)
                        sumSqRaw += (mx - truth.xPx) * (mx - truth.xPx) + (my - truth.yPx) * (my - truth.yPx)
                        n += 2
                        val ahead =
                            cascade.frames
                                .getOrNull(i + 3)
                                ?.balls
                                ?.get(id)
                        if (i + 3 <= b && ahead != null) {
                            val p = kf.predictAt(3 * dt)
                            worstAhead = maxOf(worstAhead, hypot(p.xPx - ahead.xPx, p.yPx - ahead.yPx))
                        }
                    }
                }
            }
        }
        assertTrue(n > 1000)
        assertTrue(sqrt(sumSqRaw / n) > sigma * 0.95)
        assertTrue(sqrt(sumSq / n) < sigma * 0.75)
        assertTrue(worstAhead < RADIUS_PX)
    }

    @Test
    fun `free flight without noise follows the exact parabola for variable dt`() {
        val kf = GravityKalman(GravityKalmanOptions(gPxPerS2 = G))
        kf.init(100.0, 500.0, 200.0, -900.0)
        var t = 0.0
        for (dt in listOf(0.016, 0.02, 0.033, 0.005, 0.1)) {
            kf.predict(dt)
            t += dt
        }
        val s = kf.state
        assertEquals(100 + 200 * t, s.xPx, 1e-9)
        assertEquals(500 - 900 * t + 0.5 * G * t * t, s.yPx, 1e-9)
        assertEquals(-900 + G * t, s.vyPxPerS, 1e-9)
        assertEquals(200.0, s.vxPxPerS, 1e-9)
    }

    @Test
    fun `predictAt does not change the filter and uncertainty grows with predict`() {
        val kf = GravityKalman()
        kf.init(0.0, 0.0)
        kf.update(1.0, 1.0)
        val before = kf.state
        val sigmaBefore = kf.positionSigmaPx.second
        kf.predictAt(0.5)
        assertEquals(before, kf.state)
        kf.predict(0.1)
        assertTrue(kf.positionSigmaPx.second > sigmaBefore)
    }

    @Test
    fun `a measurement pulls the estimate toward it and shrinks the uncertainty`() {
        val kf = GravityKalman(GravityKalmanOptions(measurementSigmaPx = 2.0))
        kf.init(0.0, 0.0, 0.0, 0.0)
        kf.predict(1 / 60.0)
        val sigmaBefore = kf.positionSigmaPx.first
        kf.update(10.0, 0.0)
        assertTrue(kf.state.xPx > 0)
        assertTrue(kf.state.xPx < 10)
        assertTrue(kf.positionSigmaPx.first < sigmaBefore)
    }

    @Test
    fun `recovers when the gravity is changed with setGravity`() {
        val kf = GravityKalman(GravityKalmanOptions(gPxPerS2 = 0.0))
        kf.init(0.0, 0.0, 0.0, 0.0)
        kf.setGravity(1000.0)
        kf.predict(1.0)
        assertEquals(500.0, kf.state.yPx, 1e-9)
        assertEquals(1000.0, kf.gravityPxPerS2, 0.0)
    }

    @Test
    fun `validates input and requires init`() {
        assertTrue(fails { GravityKalman(GravityKalmanOptions(measurementSigmaPx = 0.0)) } is IllegalArgumentException)
        assertTrue(fails { GravityKalman(GravityKalmanOptions(gPxPerS2 = -1.0)) } is IllegalArgumentException)
        val kf = GravityKalman()
        assertEquals(false, kf.initialized)
        assertTrue(fails { kf.predict(0.1) }!!.message!!.contains("init"))
        kf.init(0.0, 0.0)
        assertEquals(true, kf.initialized)
        assertTrue(fails { kf.predict(-0.1) } is IllegalArgumentException)
        assertTrue(fails { kf.update(0.0, 0.0, 0.0) } is IllegalArgumentException)
    }

    @Test
    fun `a known initial velocity is trusted more than an unknown one`() {
        val known = GravityKalman()
        known.init(0.0, 0.0, 100.0, 0.0)
        val unknown = GravityKalman()
        unknown.init(0.0, 0.0)
        known.predict(0.1)
        unknown.predict(0.1)
        assertTrue(known.positionSigmaPx.first < unknown.positionSigmaPx.first)
    }

    @Test
    fun `a larger sigmaPx moves the estimate less`() {
        fun make(sigma: Double): Double {
            val kf = GravityKalman()
            kf.init(0.0, 0.0, 0.0, 0.0)
            kf.predict(1 / 60.0)
            kf.update(10.0, 0.0, sigma)
            return kf.state.xPx
        }
        assertTrue(make(10.0) < make(1.0))
    }

    @Test
    fun `rejects non-finite coordinates`() {
        val kf = GravityKalman()
        assertTrue(fails { kf.init(Double.NaN, 0.0) } is IllegalArgumentException)
        kf.init(0.0, 0.0)
        assertTrue(fails { kf.update(0.0, Double.POSITIVE_INFINITY) } is IllegalArgumentException)
    }

    @Test
    fun `converges after a catch or throw velocity jump even with a wrong gravity`() {
        for (g in listOf(2400.0, 1800.0)) {
            val kf =
                GravityKalman(GravityKalmanOptions(gPxPerS2 = g, measurementSigmaPx = 2.0, accelSigmaPxPerS2 = 400.0))
            val dt = 1 / 60.0
            kf.init(0.0, 500.0, 0.0, 0.0)
            var y = 500.0
            var vy = 0.0
            var lastErr = Double.POSITIVE_INFINITY
            for (i in 0 until 60) {
                if (i == 20) vy = -1000.0
                y += vy * dt + 0.5 * 2400 * dt * dt
                vy += 2400 * dt
                kf.predict(dt)
                kf.update(0.0, y)
                lastErr = abs(kf.state.yPx - y)
            }
            assertTrue(lastErr < 3)
        }
    }

    @Test
    fun `meanAt looks back and forward along the parabola without changing the filter`() {
        val kf = GravityKalman(GravityKalmanOptions(gPxPerS2 = G))
        kf.init(100.0, 500.0, 200.0, -900.0)
        val before = kf.state
        val back = kf.meanAt(-0.1)
        assertEquals(100.0 - 20, back.first, 1e-9)
        assertEquals(500.0 + 90 + 0.5 * G * 0.01, back.second, 1e-9)
        assertEquals(500.0 - 90 + 0.5 * G * 0.01, kf.meanAt(0.1).second, 1e-9)
        assertEquals(500.0 - 90, kf.meanAt(0.1, false).second, 1e-9)
        assertEquals(before, kf.state)
    }

    @Test
    fun `a delayed measurement of the true past position leaves a correct filter unchanged`() {
        val kf = GravityKalman(GravityKalmanOptions(gPxPerS2 = G))
        kf.init(100.0, 500.0, 200.0, -900.0)
        kf.predict(0.1)
        val now = kf.state
        val past = kf.meanAt(-0.05)
        kf.updateDelayed(past.first, past.second, 0.05)
        assertEquals(now.xPx, kf.state.xPx, 1e-6)
        assertEquals(now.yPx, kf.state.yPx, 1e-6)
    }

    @Test
    fun `a delayed measurement pulls the estimate in the right direction`() {
        val kf = GravityKalman(GravityKalmanOptions(gPxPerS2 = G))
        kf.init(0.0, 0.0, 0.0, 0.0)
        kf.predict(0.1)
        val past = kf.meanAt(-0.05)
        kf.updateDelayed(past.first + 10, past.second, 0.05)
        assertTrue(kf.state.xPx > 0)
        assertTrue(fails { kf.updateDelayed(0.0, 0.0, -1.0) } is IllegalArgumentException)
    }

    @Test
    fun `restore goes back exactly to a snapshot covariance included`() {
        val kf = GravityKalman(GravityKalmanOptions(gPxPerS2 = G))
        kf.init(100.0, 500.0, 200.0, -900.0)
        kf.predict(0.02)
        kf.update(104.0, 480.0)
        val snap = kf.snapshot()
        val state = kf.state
        val sigma = kf.positionSigmaPx
        kf.predict(0.1)
        kf.update(0.0, 0.0)
        kf.restore(snap)
        assertEquals(state, kf.state)
        assertEquals(sigma, kf.positionSigmaPx)
    }

    @Test
    fun `a larger initial velocity sigma means more position uncertainty after a step`() {
        val tight = GravityKalman()
        tight.init(0.0, 0.0, 100.0, 0.0, 20.0)
        tight.predict(0.1)
        val loose = GravityKalman()
        loose.init(0.0, 0.0, 100.0, 0.0, 600.0)
        loose.predict(0.1)
        assertTrue(loose.positionSigmaPx.first > tight.positionSigmaPx.first)
    }
}
