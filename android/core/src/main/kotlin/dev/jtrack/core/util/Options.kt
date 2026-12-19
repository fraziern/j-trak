package dev.jtrack.core.util

/**
 * A number as JavaScript's `String(x)` prints it (no trailing ".0", "NaN", "Infinity"), so error messages match the
 * web app's.
 */
fun jsNumberToString(x: Double): String =
    when {
        x.isNaN() -> "NaN"
        x == Double.POSITIVE_INFINITY -> "Infinity"
        x == Double.NEGATIVE_INFINITY -> "-Infinity"
        x == Math.rint(x) && Math.abs(x) < 1e15 -> x.toLong().toString()
        else -> x.toString()
    }

/** [value] if it is finite and positive (or zero, with [allowZero]); else an IllegalArgumentException naming it. */
fun requireNumber(
    name: String,
    value: Double,
    allowZero: Boolean = false,
): Double {
    require(value.isFinite() && value >= 0 && (allowZero || value != 0.0)) {
        "$name must be ${if (allowZero) "non-negative" else "positive"}: ${jsNumberToString(value)}"
    }
    return value
}

/** [requireNumber] for each named option. */
fun requireNumbers(
    options: Map<String, Double>,
    allowZero: Boolean = false,
) {
    for ((name, value) in options) requireNumber(name, value, allowZero)
}
