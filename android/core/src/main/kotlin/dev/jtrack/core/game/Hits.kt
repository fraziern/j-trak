package dev.jtrack.core.game

import dev.jtrack.core.detect.jsRound
import dev.jtrack.core.track.Peak
import dev.jtrack.core.util.jsHypot

/**
 * A side of the center line in *video* space. On a mirrored display LEFT is drawn on the right, and neither is the
 * juggler's own left or right: label the sides for the user in the UI.
 */
enum class Side { LEFT, RIGHT }

/** Options of [evaluatePeak]; the same names, meanings and defaults as the web app's `HitOptions`. */
data class HitOptions(
    /**
     * How far below the targets' bottom edge a peak may be and still count, in target radii: a peak lower than that is
     * a low pass or a carry and is ignored, one between the target and that line is a miss.
     */
    val belowTargetRadii: Double = 1.0,
    /**
     * Judges the hit and its score against this share of the targets' radius (a sniper round's shrunken targets). The
     * lowest peak that counts stays that of the full-size target, so a shrinking target turns hits into misses.
     */
    val radiusScale: Double = 1.0,
    /**
     * The picture's scale, for the app's points that do not depend on the targets' size (SPEC N12): by the distance in
     * centimeters, misses too, and with the low-pass line a fixed distance down. Null: the web app's points.
     */
    val pxPerCm: Double? = null,
)

class HitResult(
    /** The peak, so the caller can read its track, class and time. */
    val peak: Peak,
    /** The target the peak is attributed to: the side of the center line it is on. */
    val side: Side,
    val hit: Boolean,
    /**
     * 0 for a miss; for a hit `round(100 * (1 - distPx / hitRadiusPx))`, so 100 at the center. With
     * [HitOptions.pxPerCm] it is [throwPoints], for a miss too.
     */
    val score: Int,
    /** The peak's signed offset from the target's center (peak minus target), for consistency stats. */
    val dxPx: Double,
    val dyPx: Double,
    /** Distance from the target's center. */
    val distPx: Double,
    /** The target's full radius: offsets in "target radii" are measured in this. */
    val radiusPx: Double,
    /** The radius the hit was judged against: [radiusPx], or less in a sniper round. */
    val hitRadiusPx: Double,
)

/**
 * Evaluates one peak against the targets (port of `evaluatePeak` in `hits.ts`). Returns null when the peak is below the
 * minimum height (a low pass: neither a hit nor a miss). A hit on the very edge scores 0, so count hits by `hit`.
 *
 * The side is whichever side of the center line (halfway between the circles) the peak is on, and a peak exactly on
 * the line goes to the right. A peak outside both circles is a miss for its side.
 */
fun evaluatePeak(
    peak: Peak,
    targets: TargetPair,
    options: HitOptions = HitOptions(),
): HitResult? {
    val belowRadii = options.belowTargetRadii
    require(belowRadii >= 0 && belowRadii.isFinite()) { "belowTargetRadii must be zero or positive" }
    val radiusScale = options.radiusScale
    require(radiusScale > 0 && radiusScale.isFinite()) { "radiusScale must be positive" }
    val (left, right) = targets
    for (c in listOf(left, right)) {
        require(c.xPx.isFinite() && c.yPx.isFinite() && c.radiusPx.isFinite()) { "target fields must be finite" }
    }
    require(left.radiusPx > 0 && right.radiusPx > 0) { "target radii must be positive" }
    require(left.xPx <= right.xPx) { "left target must not be right of the right one" }
    require(peak.xPx.isFinite() && peak.yPx.isFinite()) { "peak position must be finite" }
    val side = if (peak.xPx < (left.xPx + right.xPx) / 2) Side.LEFT else Side.RIGHT
    val target = if (side == Side.LEFT) left else right
    // y is down: the bottom edge is y + r, and the lowest peak that counts is `belowRadii` radii lower.
    val pxPerCm = options.pxPerCm
    val lowestYPx = target.yPx + (pxPerCm?.let { it * LOW_PASS_CM } ?: (target.radiusPx * (1 + belowRadii)))
    val dxPx = peak.xPx - target.xPx
    val dyPx = peak.yPx - target.yPx
    val distPx = jsHypot(dxPx, dyPx)
    val hitRadiusPx = target.radiusPx * radiusScale
    val hit = distPx <= hitRadiusPx
    // A peak inside a very large target is a hit however low it is.
    if (peak.yPx > lowestYPx && !(pxPerCm != null && hit)) return null
    val score =
        when {
            pxPerCm != null -> jsRound(throwPoints(distPx / pxPerCm))
            hit -> jsRound(100 * (1 - distPx / hitRadiusPx))
            else -> 0
        }
    return HitResult(
        peak,
        side,
        hit,
        score,
        dxPx,
        dyPx,
        distPx,
        target.radiusPx,
        hitRadiusPx,
    )
}
