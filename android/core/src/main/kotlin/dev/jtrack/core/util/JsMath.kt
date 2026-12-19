package dev.jtrack.core.util

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * `Math.hypot(a, b)` as V8 computes it (scale by the largest value, Kahan-summed squares), which is not always the
 * same last bit as Java's. The tracker compares distances with gates, so the port uses the web app's algorithm.
 */
fun jsHypot(
    a: Double,
    b: Double,
): Double = jsHypotOf(abs(a), abs(b), 0.0, 2)

/** Three-argument `Math.hypot`; see [jsHypot]. */
fun jsHypot(
    a: Double,
    b: Double,
    c: Double,
): Double = jsHypotOf(abs(a), abs(b), abs(c), 3)

private fun jsHypotOf(
    a: Double,
    b: Double,
    c: Double,
    count: Int,
): Double {
    var peak = 0.0
    var anyNaN = false
    for (i in 0 until count) {
        val v =
            if (i == 0) {
                a
            } else if (i == 1) {
                b
            } else {
                c
            }
        if (v.isNaN()) anyNaN = true else peak = max(peak, v)
    }
    val special =
        when {
            peak == Double.POSITIVE_INFINITY -> Double.POSITIVE_INFINITY
            anyNaN -> Double.NaN
            peak == 0.0 -> 0.0
            else -> null
        }
    if (special != null) return special
    var sum = 0.0
    var compensation = 0.0
    for (i in 0 until count) {
        val v =
            if (i == 0) {
                a
            } else if (i == 1) {
                b
            } else {
                c
            }
        val n = v / peak
        val summand = n * n - compensation
        val preliminary = sum + summand
        compensation = (preliminary - sum) - summand
        sum = preliminary
    }
    return sqrt(sum) * peak
}
