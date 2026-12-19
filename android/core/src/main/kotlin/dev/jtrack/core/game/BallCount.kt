package dev.jtrack.core.game

/**
 * How many balls the player juggles. Port of `src/game/ballCount.ts`. The player picks it; the tracker uses it to be
 * stricter about new tracks once that many balls are known, and the HUD says when fewer or more are tracked. A ball
 * count is an Int that is one of [BALL_COUNTS].
 */
val BALL_COUNTS: List<Int> = listOf(3, 4, 5)
const val DEFAULT_BALL_COUNT = 3

fun isBallCount(v: Int): Boolean = v in BALL_COUNTS

// JS `Number(text)` reads plain decimals (not "4d" or "4f", which Kotlin would accept).
private val decimal = Regex("""[+-]?(\d+\.?\d*|\.\d+)([eE][+-]?\d+)?""")

/**
 * A stored number or a menu's text as a ball count; anything else is the default. A string is trimmed; a number must
 * be whole. (Settings check [isBallCount] on the stored number, so a saved string is rejected there.)
 */
fun parseBallCount(v: Any?): Int {
    val n =
        when (v) {
            is String -> v.trim().takeIf { decimal.matches(it) }?.toDoubleOrNull()
            is Number -> v.toDouble()
            else -> null
        }
    return if (n != null && n == Math.rint(n) && isBallCount(n.toInt())) n.toInt() else DEFAULT_BALL_COUNT
}

/** How long the tracked count must differ from the ball count before it is reported. */
const val MISMATCH_SEC = 2.0

/**
 * Tells when the number of tracked balls has not matched the player's ball count for [MISMATCH_SEC] in a row. Paused
 * or empty video resets it: a ball count of 0 while nobody is juggling (or a clip is paused) is not a mismatch.
 */
class BallCountWatch {
    private var sinceSec: Double? = null

    /**
     * [tSec] is the frame's media time, [tracked] the confirmed balls (active plus held), [expected] the player's ball
     * count, [juggling] whether anything is moving. Returns the mismatch (tracked - expected) once it has lasted.
     */
    fun update(
        tSec: Double,
        tracked: Int,
        expected: Int,
        juggling: Boolean,
    ): Int? {
        if (!juggling || tracked == expected) {
            sinceSec = null
            return null
        }
        // A seek or loop back in time starts the count again.
        val before = sinceSec
        if (before != null && tSec < before) sinceSec = null
        val since = sinceSec ?: tSec.also { sinceSec = it }
        return if (tSec - since >= MISMATCH_SEC) tracked - expected else null
    }

    fun reset() {
        sinceSec = null
    }
}

/** HUD text for the tracked count, e.g. "4 of 5 balls (1 missing)". */
fun ballCountText(
    tracked: Int,
    expected: Int,
): String {
    val diff = tracked - expected
    if (diff == 0) return "$tracked of $expected balls"
    val word = if (diff < 0) "${-diff} missing" else "$diff extra"
    return "$tracked of $expected balls ($word)"
}

/** A round needs this many juggling frames with a color count before it is trusted. */
const val MIN_COLOR_FRAMES = 30

/**
 * Counts the balls of a round by their colors: each frame, the number of different identity colors among the confirmed
 * tracks. The round's count is the one seen on most frames, so a color that flickers for a frame or two does not change
 * it. Pure.
 */
class BallColorCounter {
    private val frames = LinkedHashMap<Int, Int>()

    /** [classIds] is the identity class of each confirmed (active or held) track in this frame. */
    fun observe(classIds: List<Int>) {
        val colors = classIds.toSet().size
        if (colors > 0) frames[colors] = (frames[colors] ?: 0) + 1
    }

    fun reset() {
        frames.clear()
    }

    /**
     * The ball count of the round: the color count seen on the most frames, kept to 3 to 5. With too few frames, or a
     * most-seen count under 3 (balls missed, or two of one color), [fallback].
     */
    fun detected(fallback: Int): Int {
        var best = 0
        var bestFrames = 0
        for ((colors, count) in frames) {
            if (count > bestFrames || (count == bestFrames && colors > best)) {
                best = colors
                bestFrames = count
            }
        }
        if (bestFrames < MIN_COLOR_FRAMES || best < 3) return fallback
        return if (best >= 5) {
            5
        } else if (best == 4) {
            4
        } else {
            3
        }
    }
}
