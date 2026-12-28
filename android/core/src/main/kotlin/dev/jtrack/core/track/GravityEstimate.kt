package dev.jtrack.core.track

import dev.jtrack.core.util.median
import kotlin.math.abs
import kotlin.math.sqrt

data class FlightSample(
    val tSec: Double,
    val yPx: Double,
)

/** Options of [fitGravity]; the same names and defaults as the web app's. */
data class GravityFitOptions(
    val minSamples: Int = 6,
    val minSpanSec: Double = 0.2,
    val maxRmsPx: Double = 4.0,
)

data class GravityFit(
    val gPxPerS2: Double,
    val rmsPx: Double,
    val samples: Int,
    val spanSec: Double,
)

/**
 * Least-squares parabola through the samples (in any order); null when there are too few, they span too little time,
 * the fit is poor, or the ball is not falling. Port of `fitGravity` in `src/track/gravityEstimate.ts`.
 */
fun fitGravity(
    samples: List<FlightSample>,
    opts: GravityFitOptions = GravityFitOptions(),
): GravityFit? {
    val n = samples.size
    if (n < opts.minSamples) return null
    var t0 = 0.0
    var tMin = Double.POSITIVE_INFINITY
    var tMax = Double.NEGATIVE_INFINITY
    for (s in samples) {
        if (!s.tSec.isFinite() || !s.yPx.isFinite()) return null
        t0 += s.tSec
        tMin = minOf(tMin, s.tSec)
        tMax = maxOf(tMax, s.tSec)
    }
    t0 /= n
    val spanSec = tMax - tMin
    if (spanSec < opts.minSpanSec) return null
    // Normal equations for y = a + b tau + c tau^2, tau centered on the mean time.
    val m = Array(3) { DoubleArray(3) }
    val r = DoubleArray(3)
    for (s in samples) {
        val tau = s.tSec - t0
        val basis = doubleArrayOf(1.0, tau, tau * tau)
        for (i in 0 until 3) {
            r[i] += basis[i] * s.yPx
            for (j in 0 until 3) m[i][j] += basis[i] * basis[j]
        }
    }
    val coef = solve3(m, r) ?: return null
    var sumSq = 0.0
    for (s in samples) {
        val tau = s.tSec - t0
        val e = s.yPx - (coef[0] + coef[1] * tau + coef[2] * tau * tau)
        sumSq += e * e
    }
    val rmsPx = sqrt(sumSq / n)
    val gPxPerS2 = 2 * coef[2]
    if (!(gPxPerS2 > 0) || rmsPx > opts.maxRmsPx) return null
    return GravityFit(gPxPerS2, rmsPx, n, spanSec)
}

/** Solves a 3x3 system by Gaussian elimination with pivoting; null if singular. */
private fun solve3(
    m: Array<DoubleArray>,
    r: DoubleArray,
): DoubleArray? {
    val a = Array(3) { i -> doubleArrayOf(m[i][0], m[i][1], m[i][2], r[i]) }
    for (col in 0 until 3) {
        var pivot = col
        for (row in col + 1 until 3) {
            if (abs(a[row][col]) > abs(a[pivot][col])) pivot = row
        }
        val p = a[pivot]
        val c = a[col]
        if (abs(p[col]) < 1e-12) return null
        a[pivot] = c
        a[col] = p
        for (row in col + 1 until 3) {
            val cur = a[row]
            val f = cur[col] / p[col]
            for (k in col until 4) cur[k] -= f * p[k]
        }
    }
    val x = DoubleArray(3)
    for (row in 2 downTo 0) {
        var v = a[row][3]
        for (k in row + 1 until 3) v -= a[row][k] * x[k]
        x[row] = v / a[row][row]
    }
    return x
}

/** Options of [GravityEstimator]; the same names and defaults as the web app's. */
data class GravityEstimatorOptions(
    val window: Int = 40,
    val minFits: Int = 8,
    val maxRatio: Double = 3.0,
    val maxStartRatio: Double = 5.0,
    val reseedAfter: Int = 20,
)

/** Keeps the most recent gravity fits and answers with their median. Port of `GravityEstimator`. */
class GravityEstimator(
    startPxPerS2: Double,
    private val opts: GravityEstimatorOptions = GravityEstimatorOptions(),
) {
    private val start = startPxPerS2
    private var rejectedInARow = 0
    private val fits = ArrayDeque<Double>()

    /** The estimate (the starting value until there are enough fits). */
    var gPxPerS2: Double = startPxPerS2
        private set

    init {
        require(startPxPerS2 > 0 && startPxPerS2.isFinite()) { "startPxPerS2 must be positive" }
        require(opts.window >= 1) { "window must be a positive integer" }
        require(opts.maxRatio > 1 && opts.maxStartRatio > 1) { "maxRatio and maxStartRatio must be above 1" }
    }

    /** How many fits the estimate rests on (at most `window`). */
    val fitCount: Int get() = fits.size

    /** How many fits were taken in since the start; [reset] does not set it back. */
    var totalFits = 0
        private set

    /** Back to the starting value with no fits. */
    fun reset() {
        fits.clear()
        rejectedInARow = 0
        gPxPerS2 = start
    }

    /** Adds one fit. Returns false if it was thrown out as implausible. */
    fun add(g: Double): Boolean {
        if (!(g > 0) || !g.isFinite()) return false
        val startRatio = g / start
        if (startRatio > opts.maxStartRatio || startRatio < 1 / opts.maxStartRatio) return false
        if (fits.size >= opts.minFits) {
            val ratio = g / gPxPerS2
            if (ratio > opts.maxRatio || ratio < 1 / opts.maxRatio) {
                rejectedInARow++
                if (rejectedInARow < opts.reseedAfter) return false
                fits.clear()
            }
        }
        rejectedInARow = 0
        fits.addLast(g)
        totalFits++
        if (fits.size > opts.window) fits.removeFirst()
        if (fits.size >= opts.minFits) gPxPerS2 = median(fits.toList())
        return true
    }
}
