package dev.jtrack.core.game

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

// The timed drill. Port of `src/game/drill.ts`: the round lengths on offer and the clock text.

/** Round lengths in seconds; 0 is no round (scoring runs until stopped). */
val DRILL_LENGTHS_SEC: List<Int> = listOf(0, 30, 60, 90, 120, 180)
const val DEFAULT_DRILL_SEC = 60

/** A saved or typed length when it is one on offer, else the default. */
fun parseDrillSec(v: Any?): Int {
    if (v !is Number) return DEFAULT_DRILL_SEC
    val d = v.toDouble()
    return DRILL_LENGTHS_SEC.firstOrNull { it.toDouble() == d } ?: DEFAULT_DRILL_SEC
}

private const val SECONDS_PER_MINUTE = 60

/** Seconds as `m:ss` (`1:05`); a negative or non-finite value is `0:00`. */
fun formatClock(seconds: Double): String {
    val whole = if (seconds.isFinite()) max(0.0, ceil(seconds)).toLong() else 0L
    val s = (whole % SECONDS_PER_MINUTE).toString().padStart(2, '0')
    return "${floor(whole.toDouble() / SECONDS_PER_MINUTE).toLong()}:$s"
}

/** The label of a round length in the menu. */
fun drillLabel(seconds: Int): String {
    if (seconds == 0) return "Untimed"
    return if (seconds % SECONDS_PER_MINUTE == 0) "${seconds / SECONDS_PER_MINUTE} min" else "$seconds s"
}
