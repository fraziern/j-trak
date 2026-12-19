package dev.jtrack.core.synth

import dev.jtrack.core.detect.ballColorNames
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Port of `test/synth/siteswap.ts`: synthetic juggling of any async vanilla siteswap with exact ground truth, for the
 * patterns that cross (the 4-ball drills for 5 balls) which [generateCascade] cannot make. Test support only.
 *
 * The throws go to beats in turn, hands alternating, one a beat: beat k is thrown from hand k % 2 with height
 * `throws[k % throws.size]`, landing in hand (k + h) % 2 at beat k + h. A throw of 0 is an empty beat, 1 a quick pass
 * to the other hand, 2 a ball held for two beats, 3 and more are thrown up.
 */
data class SiteswapOptions(
    /** One period of the siteswap, e.g. [5, 3, 4] or [5, 5, 5, 5, 0]. */
    val throws: List<Int>,
    val gPxPerS2: Double = 2400.0,
    val fps: Double = 60.0,
    val durationSec: Double = 10.0,
    /** Time between throws. */
    val beatSec: Double = 0.28,
    /** How long a ball is held between catch and throw, in beats. */
    val dwellBeats: Double = 0.4,
    val handSeparationPx: Double = 300.0,
    val centerXPx: Double = 640.0,
    val handYPx: Double = 500.0,
    /** One color per ball; by default red, green, blue, purple, lightblue in turn. */
    val colors: List<String>? = null,
)

/** One throw of one ball. */
data class SiteswapThrow(
    val ballId: Int,
    val beat: Int,
    val height: Int,
    val throwSec: Double,
    val landSec: Double,
    val fromHand: Int,
    val toHand: Int,
)

class SiteswapPattern(
    val balls: Int,
    val throws: List<SiteswapThrow>,
    val frames: List<SynthFrame>,
    /** The apex of every throw of 3 or more that falls inside the run, by time. */
    val peaks: List<Peak>,
)

private val swapColors = listOf("red", "green", "blue", "purple", "lightblue")

@Suppress("LongMethod", "CyclomaticComplexMethod", "ThrowsCount")
fun generateSiteswap(opts: SiteswapOptions): SiteswapPattern {
    val s = opts.throws
    require(s.isNotEmpty() && s.all { it >= 0 }) { "throws must be whole numbers, 0 or more" }
    val total = s.sum()
    require(total % s.size == 0 && total / s.size >= 1) { "the mean throw must be a whole number of balls" }
    val balls = total / s.size
    // A siteswap is valid when the landing beats (k + h) mod length are all different.
    require(s.mapIndexed { k, h -> (k + h) % s.size }.toSet().size == s.size) {
        "${s.joinToString(",")} is not a siteswap: two throws land on one beat"
    }
    val colors = opts.colors ?: List(balls) { swapColors[it % swapColors.size] }
    require(colors.size == balls) { "colors needs one entry per ball" }
    for (color in colors) require(color in ballColorNames) { "unknown ball color $color" }
    val beatSec = opts.beatSec
    val g = opts.gPxPerS2

    fun flightOf(h: Int): Double = if (h >= 3) (h - opts.dwellBeats) * beatSec else 0.0

    fun apexRiseOf(h: Int): Double = (g * (flightOf(h) * flightOf(h))) / 8
    val maxHeight = s.max()
    require(opts.handYPx - apexRiseOf(maxHeight) >= 0) { "a throw of $maxHeight would leave the frame" }

    fun handX(hand: Int): Double {
        val half = opts.handSeparationPx / 2
        return opts.centerXPx + (if (hand == 0) -half else half)
    }

    // Who throws on each beat: the ball that lands there, or a new ball while the pattern starts.
    val beats = ceil(opts.durationSec / beatSec).toInt() + 1
    val arrivals = HashMap<Int, Int>()
    val throws = mutableListOf<SiteswapThrow>()
    var nextBall = 0
    for (k in 0 until beats) {
        val h = s[k % s.size]
        if (h == 0) continue
        val ballId =
            arrivals[k] ?: run {
                val id = nextBall++
                require(id < balls) { "the siteswap needs more balls than its mean" }
                id
            }
        arrivals[k + h] = ballId
        val throwSec = k * beatSec
        throws.add(
            SiteswapThrow(
                ballId,
                k,
                h,
                throwSec,
                throwSec + (if (h >= 3) flightOf(h) else h * beatSec),
                k % 2,
                (k + h) % 2,
            ),
        )
    }
    val byBall = List(balls) { id -> throws.filter { it.ballId == id } }

    fun stateAt(
        id: Int,
        tSec: Double,
    ): BallState {
        val color = colors[id]
        val mine = byBall[id]
        val current = mine.lastOrNull { it.throwSec <= tSec }
        if (current == null) {
            return BallState(id, color, handX(mine.firstOrNull()?.fromHand ?: (id % 2)), opts.handYPx, false)
        }
        val flightSec = flightOf(current.height)
        val dt = tSec - current.throwSec
        if (current.height < 3 || dt >= flightSec) {
            // a short pass or a hold, or landed: at the hand it is going to (the pass/hold ends there)
            return BallState(id, color, handX(current.toHand), opts.handYPx, false)
        }
        val u = dt / flightSec
        val vy0 = (-g * flightSec) / 2
        return BallState(
            id,
            color,
            handX(current.fromHand) + u * (handX(current.toHand) - handX(current.fromHand)),
            opts.handYPx + vy0 * dt + 0.5 * g * dt * dt,
            true,
        )
    }

    val frameCount = floor(opts.durationSec * opts.fps).toInt() + 1
    val frames =
        List(frameCount) { index ->
            val tSec = index / opts.fps
            SynthFrame(index, tSec, List(balls) { id -> stateAt(id, tSec) })
        }
    val peaks =
        throws
            .filter { it.height >= 3 && it.throwSec + flightOf(it.height) / 2 <= opts.durationSec }
            .map {
                Peak(
                    it.ballId,
                    it.throwSec + flightOf(it.height) / 2,
                    (handX(it.fromHand) + handX(it.toHand)) / 2,
                    opts.handYPx - apexRiseOf(it.height),
                )
            }.sortedWith(compareBy<Peak> { it.tSec }.thenBy { it.ballId })
    return SiteswapPattern(balls, throws, frames, peaks)
}
