package dev.jtrack.core.game

import kotlin.math.floor

// The ball count of a siteswap, so entering one as the pattern can set Balls. Port of `src/game/siteswap.ts`. Vanilla
// ("552"), multiplex ("[54]24") and synchronous ("(4,2x)*") notation, throws 0-9 only: letters for higher throws are
// left out so that a pattern's name is never read as a siteswap. Pure.

/** The most balls a round records. */
const val MAX_SITESWAP_BALLS = 9

/** One throw, between two slots of the period: a beat, or in sync notation a beat and a hand. */
private class SwapThrow(
    val from: Int,
    val to: Int,
    val value: Int,
)

/**
 * Valid when every slot receives as many balls as it throws; the average throw value per beat is then the ball count.
 */
private fun ballsOf(
    throws: List<SwapThrow>,
    beats: Int,
): Int? {
    val owed = HashMap<Int, Int>()
    for (t in throws) {
        owed[t.from] = (owed[t.from] ?: 0) + 1
        owed[t.to] = (owed[t.to] ?: 0) - 1
    }
    if (owed.values.any { it != 0 }) return null
    val balls = throws.sumOf { it.value }.toDouble() / beats
    val whole = floor(balls)
    return if (balls == whole && balls >= 1 && balls <= MAX_SITESWAP_BALLS) whole.toInt() else null
}

private val asyncShape = Regex("""^(\d|\[\d+])+$""")
private val asyncBeat = Regex("""\d|\[\d+]""")
private val digitRe = Regex("""\d""")

private fun asyncBalls(text: String): Int? {
    if (!asyncShape.matches(text)) return null
    val beats = asyncBeat.findAll(text).map { it.value }.toList()
    val throws =
        beats.flatMapIndexed { from, beat ->
            digitRe
                .findAll(beat)
                .map {
                    val value = it.value.toInt()
                    SwapThrow(from, (from + value) % beats.size, value)
                }.toList()
        }
    return ballsOf(throws, beats.size)
}

private const val HAND = """(\dx?|\[(?:\dx?)+])"""
private const val PAIR = """\($HAND,$HAND\)"""
private val syncShape = Regex("""^($PAIR)+\*?$""")
private val syncPair = Regex(PAIR)
private val syncThrow = Regex("""(\d)(x?)""")

private fun syncBalls(text: String): Int? {
    if (!syncShape.matches(text)) return null
    var pairs = syncPair.findAll(text).map { listOf(it.groupValues[1], it.groupValues[2]) }.toList()
    // "*" repeats the whole sequence with the hands swapped.
    if (text.endsWith('*')) pairs = pairs + pairs.map { listOf(it[1], it[0]) }
    val throws = ArrayList<SwapThrow>()
    for ((beat, hands) in pairs.withIndex()) {
        for ((side, group) in hands.withIndex()) {
            for (m in syncThrow.findAll(group)) {
                val value = m.groupValues[1].toInt()
                if (value % 2 != 0) return null // both hands throw together, every second beat
                val toBeat = (beat + value / 2) % pairs.size
                val toSide = if (m.groupValues[2] == "x") 1 - side else side
                throws.add(SwapThrow(2 * beat + side, 2 * toBeat + toSide, value))
            }
        }
    }
    return ballsOf(throws, 2 * pairs.size)
}

private val whitespace = Regex("""(?U)\s+""")

/** How many balls the siteswap takes, or null when the text is not a valid one. */
fun siteswapBalls(text: String): Int? {
    val s = text.replace(whitespace, "").lowercase()
    if (s.isEmpty()) return null
    return if (s.startsWith("(")) syncBalls(s) else asyncBalls(s)
}
