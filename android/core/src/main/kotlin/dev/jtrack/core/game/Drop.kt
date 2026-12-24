package dev.jtrack.core.game

/** This long without a scored throw is a drop. Port of `src/game/drop.ts`. */
const val DROP_SEC = 2.0

/**
 * This long without a scored throw is a stop: a drop or a pause, which the app does not tell apart. The app's own (the
 * web counts [DROP_SEC]). In 19 filmed rounds missed throws left gaps of up to 1.24 s, and real stops of 1.57 s or
 * more.
 */
const val STOP_SEC = 1.5

/** A stretch of the round timeline, in seconds of footage. */
data class Period(
    val fromSec: Double,
    val toSec: Double,
)

/**
 * The drops of a round that ended at [endSec]: from a throw to the next one (or to the end) when that is [minSec] or
 * more. The wait before the first throw is not one.
 */
fun dropPeriods(
    throwTimesSec: List<Double>,
    endSec: Double,
    minSec: Double = DROP_SEC,
): List<Period> {
    val times = throwTimesSec.sorted()
    return times.mapIndexedNotNull { i, fromSec ->
        val toSec = times.getOrNull(i + 1) ?: endSec
        if (toSec - fromSec >= minSec) Period(fromSec, toSec) else null
    }
}

/** A round's stops ([STOP_SEC]), kept in its record. */
data class RoundStops(
    val count: Int,
    /** The most throws in a row without a stop. */
    val longestRun: Int,
)

fun roundStops(
    throws: List<RoundThrow>,
    endSec: Double,
): RoundStops {
    val times = throws.map { it.tSec }
    return RoundStops(dropPeriods(times, endSec, STOP_SEC).size, runLengths(times, STOP_SEC).maxOrNull() ?: 0)
}

/** "3 stops/drops". */
fun stopsText(count: Int): String = if (count == 1) "1 stop/drop" else "$count stops/drops"
