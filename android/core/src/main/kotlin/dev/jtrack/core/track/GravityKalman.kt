package dev.jtrack.core.track

import dev.jtrack.core.util.requireNumber
import kotlin.math.abs
import kotlin.math.sqrt

/** Options of [GravityKalman]; the same names and defaults as the web app's `GravityKalmanOptions`. */
data class GravityKalmanOptions(
    val gPxPerS2: Double = 2400.0,
    val measurementSigmaPx: Double = 2.0,
    val accelSigmaPxPerS2: Double = 100.0,
    val initialVelocitySigmaPxPerS: Double = 1500.0,
    val knownVelocitySigmaPxPerS: Double = 20.0,
)

data class KalmanState(
    val xPx: Double,
    val yPx: Double,
    val vxPxPerS: Double,
    val vyPxPerS: Double,
)

/** Mean and 2x2 covariance (symmetric: pp, pv, vv) of one axis. Immutable. */
private data class Axis(
    val pos: Double,
    val vel: Double,
    val pp: Double,
    val pv: Double,
    val vv: Double,
)

/** Opaque copy of a filter's state. */
class KalmanSnapshot internal constructor(
    internal val x: Any,
    internal val y: Any,
)

private fun predictAxis(
    a: Axis,
    dtSec: Double,
    accel: Double,
    q: Double,
): Axis {
    val dt2 = dtSec * dtSec
    val pp = a.pp + 2 * dtSec * a.pv + dt2 * a.vv + (q * dt2 * dt2) / 4
    val pv = a.pv + dtSec * a.vv + (q * dt2 * dtSec) / 2
    val vv = a.vv + q * dt2
    return Axis(a.pos + a.vel * dtSec + 0.5 * accel * dt2, a.vel + accel * dtSec, pp, pv, vv)
}

private fun updateAxis(
    a: Axis,
    measured: Double,
    r: Double,
): Axis {
    val s = a.pp + r
    val kPos = a.pp / s
    val kVel = a.pv / s
    val innovation = measured - a.pos
    return Axis(
        a.pos + kPos * innovation,
        a.vel + kVel * innovation,
        (1 - kPos) * a.pp,
        (1 - kPos) * a.pv,
        a.vv - kVel * a.pv,
    )
}

private fun squared(x: Double): Double = x * x

/**
 * Constant-gravity Kalman filter for one ball. Port of `src/track/gravityKalman.ts`: the same operations in the same
 * order, so the results agree with the web app's to the last bits.
 */
class GravityKalman(
    opts: GravityKalmanOptions = GravityKalmanOptions(),
) {
    private val knownVelVar = squared(requireNumber("knownVelocitySigmaPxPerS", opts.knownVelocitySigmaPxPerS))
    private var gPxPerS2 = requireNumber("gPxPerS2", opts.gPxPerS2, true)
    private val rPx2 = squared(requireNumber("measurementSigmaPx", opts.measurementSigmaPx))
    private val q = squared(requireNumber("accelSigmaPxPerS2", opts.accelSigmaPxPerS2, true))
    private val initialVelVar = squared(requireNumber("initialVelocitySigmaPxPerS", opts.initialVelocitySigmaPxPerS))
    private var x: Axis? = null
    private var y: Axis? = null

    val initialized: Boolean get() = x != null

    val gravityPxPerS2: Double get() = gPxPerS2

    /** Feed back a better gravity estimate. */
    fun setGravity(gPxPerS2: Double) {
        this.gPxPerS2 = requireNumber("gPxPerS2", gPxPerS2, true)
    }

    /** Start (or restart) at a measured position. Without a velocity the velocity variance is large. */
    fun init(
        xPx: Double,
        yPx: Double,
        vxPxPerS: Double? = null,
        vyPxPerS: Double? = null,
        velocitySigmaPxPerS: Double? = null,
    ) {
        requireNumber("xPx", abs(xPx), true)
        requireNumber("yPx", abs(yPx), true)
        val known = vxPxPerS != null && vyPxPerS != null
        val vv =
            when {
                known && velocitySigmaPxPerS != null ->
                    squared(requireNumber("velocitySigmaPxPerS", velocitySigmaPxPerS))
                known -> knownVelVar
                else -> initialVelVar
            }
        x = Axis(xPx, vxPxPerS ?: 0.0, rPx2, 0.0, vv)
        y = Axis(yPx, vyPxPerS ?: 0.0, rPx2, 0.0, vv)
    }

    /** Advance by [dtSec] (at least 0). `gravity = false` is for a ball resting in a hand. */
    fun predict(
        dtSec: Double,
        gravity: Boolean = true,
    ) {
        val (cx, cy) = require()
        requireNumber("dtSec", dtSec, true)
        x = predictAxis(cx, dtSec, 0.0, q)
        y = predictAxis(cy, dtSec, if (gravity) gPxPerS2 else 0.0, q)
    }

    /** Correct with a measured center; [sigmaPx] overrides the default measurement noise. */
    fun update(
        xPx: Double,
        yPx: Double,
        sigmaPx: Double? = null,
    ) {
        val (cx, cy) = require()
        requireNumber("xPx", abs(xPx), true)
        requireNumber("yPx", abs(yPx), true)
        val r = if (sigmaPx == null) rPx2 else squared(requireNumber("sigmaPx", sigmaPx))
        x = updateAxis(cx, xPx, r)
        y = updateAxis(cy, yPx, r)
    }

    /** A copy of the filter state, to go back to (see [restore]). */
    fun snapshot(): KalmanSnapshot {
        val (cx, cy) = require()
        return KalmanSnapshot(cx, cy)
    }

    /** Go back to a state taken with [snapshot]. */
    fun restore(snapshot: KalmanSnapshot) {
        x = snapshot.x as Axis
        y = snapshot.y as Axis
    }

    val state: KalmanState
        get() {
            val (cx, cy) = require()
            return KalmanState(cx.pos, cy.pos, cx.vel, cy.vel)
        }

    /** Position std. dev. per axis, for gating. */
    val positionSigmaPx: Pair<Double, Double>
        get() {
            val (cx, cy) = require()
            return Pair(sqrt(cx.pp), sqrt(cy.pp))
        }

    /** The state [horizonSec] ahead, without changing the filter. */
    fun predictAt(horizonSec: Double): KalmanState {
        val (cx, cy) = require()
        requireNumber("horizonSec", horizonSec, true)
        val px = predictAxis(cx, horizonSec, 0.0, q)
        val py = predictAxis(cy, horizonSec, gPxPerS2, q)
        return KalmanState(px.pos, py.pos, px.vel, py.vel)
    }

    /** Where the ball was (negative [horizonSec]) or will be, mean only, without changing the filter. */
    fun meanAt(
        horizonSec: Double,
        gravity: Boolean = true,
    ): Pair<Double, Double> {
        val (cx, cy) = require()
        require(horizonSec.isFinite()) { "horizonSec must be finite" }
        return Pair(
            cx.pos + cx.vel * horizonSec,
            cy.pos + cy.vel * horizonSec + 0.5 * (if (gravity) gPxPerS2 else 0.0) * squared(horizonSec),
        )
    }

    /**
     * Correct with a measurement of the ball's center [lagSec] ago (a detection that arrives after its frame). An
     * approximation that is close for small lags.
     */
    fun updateDelayed(
        xPx: Double,
        yPx: Double,
        lagSec: Double,
        sigmaPx: Double? = null,
        gravity: Boolean = true,
    ) {
        val (cx, cy) = require()
        requireNumber("lagSec", lagSec, true)
        requireNumber("xPx", abs(xPx), true)
        requireNumber("yPx", abs(yPx), true)
        val past = meanAt(-lagSec, gravity)
        val base = if (sigmaPx == null) rPx2 else squared(requireNumber("sigmaPx", sigmaPx))
        val lag2 = lagSec * lagSec
        x = updateAxis(cx, xPx + (cx.pos - past.first), base + lag2 * cx.vv)
        y = updateAxis(cy, yPx + (cy.pos - past.second), base + lag2 * cy.vv)
    }

    private fun require(): Pair<Axis, Axis> {
        val cx = x
        val cy = y
        check(cx != null && cy != null) { "GravityKalman: call init first" }
        return Pair(cx, cy)
    }
}
