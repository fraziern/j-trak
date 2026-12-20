package dev.jtrack.core.game

import dev.jtrack.core.track.Peak
import dev.jtrack.core.track.TrailPoint
import kotlin.math.abs
import kotlin.math.max

// Visible arcs (SPEC 8.1). Port of `src/game/throwArcs.ts`. Pure: no clock. When a throw's peak is scored, its whole
// arc, launch to catch, is rebuilt from the peak's parabola and kept so the player can see where the round's throws
// went. Everything is in unmirrored video pixels, as the tracker's positions are.
//
// The arc is the fit the peak detector made, not the measured path: apex and gravity give the height, a straight line
// gives x. The launch is the oldest tracked point that still lies on that parabola (the ball held in the hand does
// not), and the catch is the launch mirrored about the apex, so the arc is smooth, ignores detector jitter, and carries
// on through the part of a high throw that leaves the top of the frame.

/** Points along an arc: enough for a smooth curve. */
private const val ARC_POINT_COUNT = 24

/** Which way an arc travels from the throw to the catch: left to right or right to left. */
enum class ArcDirection { LTR, RTL }

/**
 * The direction as the player sees it. The arcs are in unmirrored video pixels; a mirrored display flips them, so an
 * arc that goes left to right in the video goes right to left on the screen.
 */
fun screenDirection(
    direction: ArcDirection,
    mirrored: Boolean,
): ArcDirection =
    when {
        !mirrored -> direction
        direction == ArcDirection.LTR -> ArcDirection.RTL
        else -> ArcDirection.LTR
    }

data class Arc(
    /** The peak the arc belongs to, to score it again (auto-correct). */
    val peak: Peak,
    /** Which way it travels, launch to catch, in video space ([screenDirection] for the display). */
    val direction: ArcDirection,
    /** Launch to catch, oldest first. */
    val points: List<Pt>,
    val startSec: Double,
    val endSec: Double,
)

data class ArcOptions(
    /** The ball's size, which scales how far from the parabola a point may be. */
    val ballSizePx: Double,
    /** Fewest tracked points on the parabola for an arc. Default 4, like the peak fit. */
    val minSamples: Int = 4,
    /** A point is on the parabola when it is within this many ball sizes of it. Default 0.2. */
    val toleranceFrac: Double = 0.2,
)

private const val MIN_TOLERANCE_PX = 4.0
private const val AFTER_APEX_SEC = 0.5
private const val HALF = 0.5

/**
 * The arc of the throw behind [peak], from the track's trail and the gravity in px/s². Null when too few tracked points
 * lie on the parabola, or none was seen before the apex (no launch to start from).
 */
fun buildArc(
    peak: Peak,
    trail: List<TrailPoint>,
    gPxPerS2: Double,
    options: ArcOptions,
): Arc? {
    if (!(gPxPerS2 > 0) || !gPxPerS2.isFinite()) return null
    val tolPx = max(MIN_TOLERANCE_PX, options.toleranceFrac * options.ballSizePx)

    fun onParabola(p: TrailPoint): Boolean {
        val dt = p.tSec - peak.tSec
        return abs(p.yPx - (peak.yPx + HALF * gPxPerS2 * dt * dt)) <= tolPx
    }
    // Walk back from the newest point near the apex over the points on the parabola; two misses in a row end it (one
    // outlier does not).
    var firstIndex = -1
    var misses = 0
    var lastIndex = -1
    for (i in trail.indices.reversed()) {
        val p = trail[i]
        if (p.tSec > peak.tSec + AFTER_APEX_SEC) continue // well after the apex: not part of the flight shown
        if (lastIndex < 0) lastIndex = i
        if (onParabola(p)) {
            firstIndex = i
            misses = 0
        } else if (++misses >= 2) {
            break
        }
    }
    if (firstIndex < 0) return null
    val used = trail.subList(firstIndex, lastIndex + 1).filter { onParabola(it) }
    if (used.size < options.minSamples) return null
    val startSec = used[0].tSec
    if (!(startSec < peak.tSec)) return null // nothing seen rising: no launch to start from
    val endSec = 2 * peak.tSec - startSec
    // x is a straight line through the apex: its slope is the least-squares slope of the points.
    val meanT = used.fold(0.0) { sum, p -> sum + p.tSec } / used.size
    val meanX = used.fold(0.0) { sum, p -> sum + p.xPx } / used.size
    var sxt = 0.0
    var stt = 0.0
    for (p in used) {
        sxt += (p.tSec - meanT) * (p.xPx - meanX)
        stt += (p.tSec - meanT) * (p.tSec - meanT)
    }
    val vxPxPerS = if (stt > 0) sxt / stt else 0.0
    val points =
        (0 until ARC_POINT_COUNT).map { k ->
            val dt = startSec + ((endSec - startSec) * k) / (ARC_POINT_COUNT - 1) - peak.tSec
            Pt(peak.xPx + vxPxPerS * dt, peak.yPx + HALF * gPxPerS2 * dt * dt)
        }
    // Straight up and down is a tie: it counts as left to right.
    val direction = if (vxPxPerS >= 0) ArcDirection.LTR else ArcDirection.RTL
    return Arc(peak, direction, points, startSec, endSec)
}

/** How long an arc stays on screen after the ball is caught, fading, seconds. */
const val DEFAULT_ARC_FADE_SEC = 4.0

/** Arcs kept per round for the dashboard (a 5-minute round throws a few hundred). */
const val DEFAULT_MAX_ARCS = 1000

class FadingArc(
    val arc: Arc,
    /** 1 while the ball is in the air, then falling to 0 over the fade time. */
    val alpha: Double,
)

/**
 * The arcs of a round. Every scored throw's arc is kept with whether it counts (a peak scored low, or not at all,
 * leaves nothing on screen), because auto-correcting the targets scores throws again and a low pass can become a
 * counted throw. The screen shows the counted arcs of the last few seconds, fading; the dashboard shows all the counted
 * ones.
 */
class ArcStore(
    private val maxArcs: Int = DEFAULT_MAX_ARCS,
) {
    private class Entry(
        val arc: Arc,
        var counted: Boolean,
    )

    private val entries = ArrayDeque<Entry>()

    init {
        require(maxArcs >= 1) { "maxArcs must be a positive integer" }
    }

    fun add(
        arc: Arc,
        counted: Boolean,
    ) {
        entries.addLast(Entry(arc, counted))
        while (entries.size > maxArcs) entries.removeFirst()
    }

    /** Scored again: the arc of [peak] counts or does not. */
    fun setCounted(
        peak: Peak,
        counted: Boolean,
    ) {
        entries.firstOrNull { it.arc.peak === peak }?.counted = counted
    }

    /**
     * The counted arcs to draw at media time [nowSec], oldest first, each with its opacity: full until the catch, then
     * fading out over [fadeSec]. An arc from a later time (the clip looped or was rewound) is not shown.
     */
    fun visible(
        nowSec: Double,
        fadeSec: Double = DEFAULT_ARC_FADE_SEC,
    ): List<FadingArc> {
        val shown = ArrayList<FadingArc>()
        for (e in entries) {
            if (!e.counted || nowSec < e.arc.peak.tSec) continue
            val alpha = if (nowSec <= e.arc.endSec) 1.0 else 1 - (nowSec - e.arc.endSec) / fadeSec
            if (alpha > 0) shown.add(FadingArc(e.arc, alpha))
        }
        return shown
    }

    /** All the counted arcs, oldest first: the round's trails on the dashboard. */
    fun counted(): List<Arc> = entries.filter { it.counted }.map { it.arc }

    val size: Int get() = entries.size

    fun clear() {
        entries.clear()
    }
}
