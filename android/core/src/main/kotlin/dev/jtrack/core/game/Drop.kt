package dev.jtrack.core.game

/** This long without a scored throw is a drop. Port of `src/game/drop.ts`. */
const val DROP_SEC = 2.0

/** A stretch of the round timeline, in seconds of footage. */
data class Period(
    val fromSec: Double,
    val toSec: Double,
)

/**
 * The drops of a round that ended at [endSec]: from a throw to the next one (or to the end) when that is [DROP_SEC] or
 * more. The wait before the first throw is not one.
 */
fun dropPeriods(
    throwTimesSec: List<Double>,
    endSec: Double,
): List<Period> {
    val times = throwTimesSec.sorted()
    return times.mapIndexedNotNull { i, fromSec ->
        val toSec = times.getOrNull(i + 1) ?: endSec
        if (toSec - fromSec >= DROP_SEC) Period(fromSec, toSec) else null
    }
}
