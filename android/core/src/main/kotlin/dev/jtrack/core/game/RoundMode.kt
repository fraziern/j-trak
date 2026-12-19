package dev.jtrack.core.game

import kotlin.math.max

/**
 * The kinds of round. Port of `src/game/roundMode.ts`. Pure.
 *
 * - basic: scoring only.
 * - beat: the metronome ticks while scoring and rewards a steady throw rate.
 * - sniper: the targets shrink through the last seconds of a timed round.
 */
enum class RoundMode(
    /** The name the settings and the track log save it under. */
    val code: String,
) {
    BASIC("basic"),
    BEAT("beat"),
    SNIPER("sniper"),
    ;

    companion object {
        /** The mode saved under [code], or null for anything else (the web's `isRoundMode`). */
        fun fromCode(code: String?): RoundMode? = entries.firstOrNull { it.code == code }
    }
}

/** The targets start shrinking this many seconds before the round ends. */
const val SNIPER_SHRINK_SEC = 20.0

/** The share of their radius the targets have left when the clock reaches zero. */
const val SNIPER_MIN_SCALE = 0.5

/**
 * The targets' radius as a share of their set size, with [secondsLeft] on a sniper round's clock: 1 until
 * [SNIPER_SHRINK_SEC] are left, then falling evenly to [SNIPER_MIN_SCALE] at zero.
 */
fun sniperScaleAt(secondsLeft: Double): Double {
    if (!(secondsLeft < SNIPER_SHRINK_SEC)) return 1.0
    val gone = 1 - max(0.0, secondsLeft) / SNIPER_SHRINK_SEC
    return 1 - (1 - SNIPER_MIN_SCALE) * gone
}
