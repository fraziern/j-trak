package dev.jtrack.core.util

/** Exponential moving average. The first sample initializes it (no 0 sentinel). Port of `src/util/ema.ts`. */
class Ema(
    private val alpha: Double,
) {
    init {
        require(alpha > 0.0 && alpha <= 1.0) { "alpha must be in (0, 1], got $alpha" }
    }

    /** NaN until the first sample. */
    var value: Double = Double.NaN
        private set

    fun add(sample: Double): Double {
        value = if (value.isNaN()) sample else value + alpha * (sample - value)
        return value
    }

    fun reset() {
        value = Double.NaN
    }
}
