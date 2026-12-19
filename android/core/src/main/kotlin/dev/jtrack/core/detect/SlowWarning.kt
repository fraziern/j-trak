package dev.jtrack.core.detect

import java.util.Locale

/** A round trip slower than this (wall-clock ms, frame to result) is too slow to follow a throw. */
const val SLOW_ROUND_TRIP_MS = 80.0

/** The average includes the model's cold first rounds; wait for this many before judging it. */
const val MIN_ROUNDS_FOR_WARNING = 15

/** The warning to show, or null while the detector is fast enough or not yet judged. Port of `slowWarning.ts`. */
fun slowDetectorWarning(
    roundTripMs: Double,
    rounds: Int,
): String? {
    if (rounds < MIN_ROUNDS_FOR_WARNING || !(roundTripMs > SLOW_ROUND_TRIP_MS)) return null
    val ms = String.format(Locale.US, "%.0f", roundTripMs)
    return "detector slow ($ms ms a round): tracking degrades. Keep the phone cool and the charger handy"
}
