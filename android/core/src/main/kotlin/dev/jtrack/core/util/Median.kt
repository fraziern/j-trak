package dev.jtrack.core.util

/** The median; 0 for no values. Port of `src/util/median.ts`. */
fun median(values: List<Double>): Double {
    val sorted = values.sorted()
    val mid = sorted.size shr 1
    return when {
        sorted.isEmpty() -> 0.0
        sorted.size % 2 == 1 -> sorted[mid]
        else -> (sorted[mid - 1] + sorted[mid]) / 2
    }
}
