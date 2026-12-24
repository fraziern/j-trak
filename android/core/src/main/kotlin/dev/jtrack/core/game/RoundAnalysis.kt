package dev.jtrack.core.game

import dev.jtrack.core.util.jsHypot
import kotlin.math.max
import kotlin.math.sqrt

// The consistency and endurance numbers kept with each finished round (SPEC 8.2). Port of `src/game/roundAnalysis.ts`.
// Pure: built from the round's throws and the seconds of footage it covered.

/** A third of a round needs this many throws before its accuracy or spread is compared. */
const val MIN_THIRD_THROWS = 3

/** Throws in a row with no drop (a gap of [minSec] or more) between them, oldest first. */
fun runLengths(
    throwTimesSec: List<Double>,
    minSec: Double = DROP_SEC,
): List<Int> {
    val times = throwTimesSec.sorted()
    val runs = ArrayList<Int>()
    var current = 0
    times.forEachIndexed { i, t ->
        if (i > 0 && t - times[i - 1] >= minSec) {
            runs.add(current)
            current = 0
        }
        current++
    }
    if (current > 0) runs.add(current)
    return runs
}

private fun meanSquare(t: List<RoundThrow>) = meanOrNull(t.map { it.upRadii * it.upRadii + it.outRadii * it.outRadii })

fun analyzeRound(
    throws: List<RoundThrow>,
    endSec: Double,
): RoundAnalysis {
    val times = throws.map { it.tSec }
    val runs = runLengths(times)
    val drops = dropPeriods(times, endSec)
    val droppedSec = drops.fold(0.0) { a, d -> a + (d.toSec - d.fromSec) }
    val firstSec = times.minOrNull() ?: endSec
    val liveSec = endSec - firstSec
    val parts = pooledSpreadParts(throws)
    val tempo = tempoOf(throws)
    val gapMean = meanOrNull(tempo.gapsSec)
    val gapSd = sampleSd(tempo.gapsSec)
    val thirds = firstAndLastThird(throws, endSec)
    val first = thirds.first
    val last = thirds.last
    val compared = first.throws >= MIN_THIRD_THROWS && last.throws >= MIN_THIRD_THROWS
    val firstAccuracy = first.accuracy
    val lastAccuracy = last.accuracy
    val firstSpread = first.spreadRadii
    val lastSpread = last.spreadRadii
    return RoundAnalysis(
        spreadTargetRadii =
            if (throws.size >= 2) sqrt(meanSquare(throws) ?: 0.0) else null,
        spreadOwnRadii = parts?.let { jsHypot(it.upRadii, it.outRadii) },
        heightSdRadii = parts?.upRadii,
        widthSdRadii = parts?.outRadii,
        drops = drops.size,
        // Over the whole round's time (the wait before the first throw included), unlike `activeFrac`.
        dropsPerMin = if (throws.isNotEmpty() && endSec > 0) drops.size / (endSec / 60) else null,
        longestRun = runs.maxOrNull() ?: 0,
        meanRun = meanOrNull(runs.map { it.toDouble() }),
        bpm = tempo.averageBpm,
        bpmSdPct = if (gapMean != null && gapMean > 0 && gapSd != null) (100 * gapSd) / gapMean else null,
        activeFrac = if (throws.isNotEmpty() && liveSec > 0) max(0.0, 1 - droppedSec / liveSec) else null,
        accuracyChange =
            if (compared && firstAccuracy != null && lastAccuracy != null) lastAccuracy - firstAccuracy else null,
        spreadChange = if (compared && firstSpread != null && lastSpread != null) lastSpread - firstSpread else null,
    )
}
