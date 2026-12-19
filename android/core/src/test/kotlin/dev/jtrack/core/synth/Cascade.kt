package dev.jtrack.core.synth

import dev.jtrack.core.detect.Box
import dev.jtrack.core.detect.Detection
import dev.jtrack.core.detect.ballColorNames
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sqrt

/** Port of `test/synth/cascade.ts`: synthetic juggling trajectories with exact ground truth. Test support only. */
enum class PatternKind { CASCADE, FOUNTAIN, SYNC }

private val defaultColors = listOf("red", "green", "blue", "purple", "lightblue")

data class CascadeOptions(
    val balls: Int = 3,
    val pattern: PatternKind? = null,
    val gPxPerS2: Double = 2400.0,
    val fps: Double = 60.0,
    val durationSec: Double = 10.0,
    val beatSec: Double = 0.28,
    val dwellBeats: Double = 0.4,
    val handSeparationPx: Double = 300.0,
    val centerXPx: Double = 640.0,
    val handYPx: Double = 500.0,
    val colors: List<String>? = null,
)

data class BallState(
    val id: Int,
    val color: String,
    val xPx: Double,
    val yPx: Double,
    val inFlight: Boolean,
)

data class SynthFrame(
    val index: Int,
    val tSec: Double,
    val balls: List<BallState>,
)

data class Peak(
    val ballId: Int,
    val tSec: Double,
    val xPx: Double,
    val yPx: Double,
)

class Cascade(
    val flightSec: Double,
    val frames: List<SynthFrame>,
    val peaks: List<Peak>,
    private val stateFn: (Int, Double) -> BallState,
) {
    fun stateAt(
        id: Int,
        tSec: Double,
    ): BallState = stateFn(id, tSec)
}

@Suppress("LongMethod")
fun generateCascade(opts: CascadeOptions = CascadeOptions()): Cascade {
    val balls = opts.balls
    val pattern = opts.pattern ?: if (balls % 2 == 1) PatternKind.CASCADE else PatternKind.FOUNTAIN
    val colors = opts.colors ?: List(balls) { defaultColors[it % defaultColors.size] }
    if (pattern == PatternKind.CASCADE) {
        require(balls >= 3 && balls % 2 == 1) { "a cascade needs an odd ball count of at least 3, got $balls" }
    } else {
        require(balls >= 2 && balls % 2 == 0) { "a $pattern needs an even ball count of at least 2, got $balls" }
    }
    require(colors.size == balls) { "colors needs one entry per ball" }
    require(opts.dwellBeats >= 0 && opts.dwellBeats < balls) { "dwellBeats out of range" }
    val sync = pattern == PatternKind.SYNC
    val flightSec = (balls - opts.dwellBeats) * opts.beatSec
    val apexYPx = opts.handYPx - (opts.gPxPerS2 * flightSec * flightSec) / 8
    require(apexYPx >= 0) { "throws would leave the frame (apex y $apexYPx px)" }
    val periodSec = balls * opts.beatSec

    fun handX(hand: Int): Double {
        val half = opts.handSeparationPx / 2
        return opts.centerXPx + (if (hand == 0) -half else half)
    }
    val vy0 = (-opts.gPxPerS2 * flightSec) / 2

    fun firstThrowSec(id: Int): Double = (if (sync) id shr 1 else id) * (if (sync) 2 else 1) * opts.beatSec

    fun throwHand(
        id: Int,
        m: Int,
    ): Int = if (sync) id % 2 else (id + m * balls) % 2

    fun landHand(
        id: Int,
        m: Int,
    ): Int = if (pattern == PatternKind.CASCADE) 1 - throwHand(id, m) else throwHand(id, m)

    fun stateAt(
        id: Int,
        tSec: Double,
    ): BallState {
        val color = colors[id]
        val first = firstThrowSec(id)
        if (tSec < first) return BallState(id, color, handX(id % 2), opts.handYPx, false)
        val m = floor((tSec - first) / periodSec).toInt()
        val throwSec = first + m * periodSec
        val hand = throwHand(id, m)
        val land = landHand(id, m)
        val dt = tSec - throwSec
        if (dt >= flightSec) return BallState(id, color, handX(land), opts.handYPx, false)
        val u = dt / flightSec
        return BallState(
            id,
            color,
            handX(hand) + u * (handX(land) - handX(hand)),
            opts.handYPx + vy0 * dt + 0.5 * opts.gPxPerS2 * dt * dt,
            true,
        )
    }

    val frameCount = floor(opts.durationSec * opts.fps).toInt() + 1
    val frames =
        List(frameCount) { index ->
            val tSec = index / opts.fps
            SynthFrame(index, tSec, List(balls) { id -> stateAt(id, tSec) })
        }
    val peaks = mutableListOf<Peak>()
    for (id in 0 until balls) {
        var m = 0
        while (true) {
            val tSec = firstThrowSec(id) + m * periodSec + flightSec / 2
            if (tSec > opts.durationSec) break
            peaks.add(
                Peak(
                    id,
                    tSec,
                    (handX(throwHand(id, m)) + handX(landHand(id, m))) / 2,
                    opts.handYPx - (opts.gPxPerS2 * flightSec * flightSec) / 8,
                ),
            )
            m++
        }
    }
    val sorted = peaks.sortedWith(compareBy<Peak> { it.tSec }.thenBy { it.ballId })
    return Cascade(flightSec, frames, sorted, ::stateAt)
}

data class ObserveOptions(
    val noiseSigmaPx: Double = 0.0,
    val dropProb: Double = 0.0,
    val everyFrames: Int = 1,
    val ballRadiusPx: Double = 10.0,
    val detectHeld: Boolean = true,
    val seed: Int = 1,
    val plainBalls: Boolean = false,
)

/** Deterministic uniform [0, 1) generator (mulberry32), bit-for-bit the web one. */
fun seededRandom(seed: Int): () -> Double {
    var a = seed
    return {
        a += 0x6d2b79f5
        var t = a
        t = (t xor (t ushr 15)) * (t or 1)
        t = t xor (t + (t xor (t ushr 7)) * (t or 61))
        (t xor (t ushr 14)).toUInt().toDouble() / 4294967296.0
    }
}

/** What a detector would report for each frame (noise, drops, lower cadence); `result[i]` belongs to `frames[i]`. */
fun observe(
    frames: List<SynthFrame>,
    opts: ObserveOptions = ObserveOptions(),
): List<List<Detection>> {
    val unknownClass = ballColorNames.indexOf("unknown")
    require(opts.noiseSigmaPx >= 0) { "noiseSigmaPx must be >= 0" }
    require(opts.ballRadiusPx > 0) { "ballRadiusPx must be positive" }
    require(opts.everyFrames >= 1) { "everyFrames must be an integer >= 1" }
    require(opts.dropProb in 0.0..1.0) { "dropProb must be in [0, 1]" }
    val random = seededRandom(opts.seed)

    fun gaussian(): Double = sqrt(-2 * ln(1 - random())) * cos(2 * PI * random())
    val r = opts.ballRadiusPx
    return frames.map { frame ->
        if (frame.index % opts.everyFrames != 0) {
            emptyList()
        } else {
            val out = mutableListOf<Detection>()
            for (ball in frame.balls) {
                val dropped = random() < opts.dropProb
                val x = ball.xPx + opts.noiseSigmaPx * gaussian()
                val y = ball.yPx + opts.noiseSigmaPx * gaussian()
                if (dropped || (!ball.inFlight && !opts.detectHeld)) continue
                out.add(
                    Detection(
                        Box(x - r, y - r, x + r, y + r),
                        0.9,
                        if (opts.plainBalls) unknownClass else ballColorNames.indexOf(ball.color),
                    ),
                )
            }
            out
        }
    }
}
