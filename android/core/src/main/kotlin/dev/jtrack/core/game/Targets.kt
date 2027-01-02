package dev.jtrack.core.game

import dev.jtrack.core.util.jsHypot
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The two symmetrical targets. Port of `src/game/targets.ts`. Pure; unmirrored video pixels.
 *
 * One [Target] is stored, relative to the pattern box so it follows the box when that is moved, resized or rescaled to
 * another frame size; the second circle is always derived by mirroring about the box's vertical center line. The stored
 * target is the right-hand one: [xFrac] is its distance from the center line in half box widths, [yFrac] its height
 * below the box top in box heights (negative is above the box), [radiusFrac] its radius in box widths.
 */
data class Target(
    val xFrac: Double,
    val yFrac: Double,
    val radiusFrac: Double,
)

data class Circle(
    val xPx: Double,
    val yPx: Double,
    val radiusPx: Double,
)

data class TargetPair(
    val left: Circle,
    val right: Circle,
)

/** Radius range of the slider, in box widths. */
const val MIN_RADIUS_FRAC = 0.02
const val MAX_RADIUS_FRAC = 0.25
const val DEFAULT_RADIUS_FRAC = 0.1

/** A radius kept in the slider's range; the [fallback] for anything that is not finite. */
fun clampRadiusFrac(
    radiusFrac: Double?,
    fallback: Double,
    maxRadiusFrac: Double = MAX_RADIUS_FRAC,
): Double =
    if (radiusFrac != null && radiusFrac.isFinite()) {
        min(maxRadiusFrac, max(MIN_RADIUS_FRAC, radiusFrac))
    } else {
        fallback
    }

private fun clamp(
    v: Double,
    lo: Double,
    hi: Double,
): Double = min(max(v, lo), hi)

/** The default: both circles in the top corners of the box, touching its top and side edges. */
fun defaultTarget(
    box: PatternBox,
    radiusFrac: Double = DEFAULT_RADIUS_FRAC,
): Target {
    val widthPx = box.x2 - box.x1
    val heightPx = box.y2 - box.y1
    val radiusPx = radiusFrac * widthPx
    return Target(max(0.0, 1 - radiusPx / (widthPx / 2)), radiusPx / heightPx, radiusFrac)
}

/** The target's circle on the right of the center line, and its mirror image on the left. */
fun targetCircles(
    box: PatternBox,
    target: Target,
): TargetPair {
    val widthPx = box.x2 - box.x1
    val heightPx = box.y2 - box.y1
    val cx = centerXPx(box)
    val dxPx = target.xFrac * (widthPx / 2)
    val yPx = box.y1 + target.yFrac * heightPx
    val radiusPx = target.radiusFrac * widthPx
    return TargetPair(Circle(cx - dxPx, yPx, radiusPx), Circle(cx + dxPx, yPx, radiusPx))
}

/** Both circles at [scale] times their radius, about the same centers (a sniper round). */
fun scalePair(
    pair: TargetPair,
    scale: Double,
): TargetPair =
    TargetPair(
        pair.left.copy(radiusPx = pair.left.radiusPx * scale),
        pair.right.copy(radiusPx = pair.right.radiusPx * scale),
    )

/** How far the circles went in a [TargetEditor.shift]. */
data class Shifted(
    val dxPx: Double,
    val dyPx: Double,
)

/** A target's place in the box, without its radius. */
data class Place(
    val xFrac: Double,
    val yFrac: Double,
)

/**
 * Where the target's center goes (`xFrac`) when its radius changes from the one in [placed]: the gap between the two
 * circles' inner edges stays the same. Circles that overlap keep their centers until they are small enough to just
 * touch. The centers go no farther out than [maxXFrac], unless they were placed there.
 */
fun xFracForRadius(
    placed: Target,
    radiusFrac: Double,
    maxXFrac: Double = Double.POSITIVE_INFINITY,
): Double {
    // xFrac is in half box widths and the radius in whole ones, hence the factor 2.
    val gapFrac = placed.xFrac - 2 * placed.radiusFrac
    if (gapFrac < 0) return min(placed.xFrac, 2 * radiusFrac)
    return min(gapFrac + 2 * radiusFrac, max(maxXFrac, placed.xFrac))
}

/**
 * A drag moves the circles, or (grabbed at the edge) resizes them by the distance from where the grabbed center was,
 * or (with Shift, anywhere) shifts both together by moving the box they hang on.
 */
private sealed interface TargetDrag {
    val start: Target

    class Shift(
        val fromX: Double,
        val fromY: Double,
        val startBox: PatternBox,
        override val start: Target,
    ) : TargetDrag

    class Move(
        val grabDx: Double,
        val grabDy: Double,
        override val start: Target,
    ) : TargetDrag

    class Resize(
        val centerXPx: Double,
        val centerYPx: Double,
        override val start: Target,
    ) : TargetDrag
}

/**
 * Holds the target and edits it with the pointer: drag either circle and both move, symmetrically about the center
 * line (dragging one across the line just swaps which side is which). The circle centers stay inside the frame.
 *
 * [getBox] is the pattern box now, or null while there is none. [moveBox] puts the box somewhere else (a shift-drag
 * moves both targets by moving it); without it Shift does nothing.
 */
@Suppress("TooManyFunctions")
class TargetEditor(
    private val getBox: () -> PatternBox?,
    private val moveBox: ((PatternBox) -> Unit)? = null,
    private val maxRadiusFrac: Double = MAX_RADIUS_FRAC,
) {
    private var targetValue: Target? = null

    /** The target as it was last placed (not resized): its gap is the one a new radius keeps. */
    private var placed: Target? = null
    private var drag: TargetDrag? = null
    private var frameWidthPx = 0.0
    private var frameHeightPx = 0.0

    /** The radius in box widths, kept apart from the target so it can be set before there is a box or mid-drag. */
    var radiusFrac = DEFAULT_RADIUS_FRAC
        private set

    /** The target, made on first use from the default (needs a box); null while there is no box. */
    val target: Target?
        get() {
            if (targetValue == null) {
                val box = getBox() ?: return null
                placeTarget(defaultTarget(box, radiusFrac))
            }
            return targetValue
        }

    private fun placeTarget(t: Target) {
        targetValue = t
        placed = t
    }

    /** Both circles now, or null while there is no box. */
    val circles: TargetPair?
        get() {
            val box = getBox()
            val t = target
            return if (box == null || t == null) null else targetCircles(box, t)
        }

    val dragging: Boolean get() = drag != null

    fun setFrame(
        widthPx: Double,
        heightPx: Double,
    ) {
        if (!(widthPx > 0) || !(heightPx > 0)) return
        if (widthPx == frameWidthPx && heightPx == frameHeightPx) return
        drag = null // the coordinates the drag was in are gone (the box scales on its own)
        frameWidthPx = widthPx
        frameHeightPx = heightPx
    }

    /** Which circle (if any) a pointer at (x, y) is over; the right one when both are in reach. */
    fun hover(
        x: Double,
        y: Double,
        tolPx: Double,
    ): Side? {
        val pair = circles ?: return null
        val dRight = jsHypot(x - pair.right.xPx, y - pair.right.yPx)
        val dLeft = jsHypot(x - pair.left.xPx, y - pair.left.yPx)
        val reach = pair.right.radiusPx + tolPx
        if (dRight > reach && dLeft > reach) return null
        return if (dRight <= dLeft) Side.RIGHT else Side.LEFT
    }

    /** Whether (x, y) is on a circle's edge (its outer band, where a drag resizes) rather than in its body. */
    fun onEdge(
        x: Double,
        y: Double,
        tolPx: Double,
    ): Boolean {
        val side = hover(x, y, tolPx)
        val pair = circles
        if (side == null || pair == null) return false
        val c = if (side == Side.LEFT) pair.left else pair.right
        val d = jsHypot(x - c.xPx, y - c.yPx)
        // A small circle keeps a body to grab: the edge band is at most the outer half.
        return d >= c.radiusPx - min(tolPx, c.radiusPx / 2)
    }

    /**
     * Grabs the circle under the pointer. In its body, keeps the offset from the center so it does not jump; at its
     * edge, resizes. With [shift], grabs both circles wherever the pointer is.
     */
    fun pointerDown(
        x: Double,
        y: Double,
        tolPx: Double,
        shift: Boolean = false,
    ) {
        if (shift) {
            val startBox = getBox()
            val start = target
            if (moveBox != null && startBox != null && start != null) drag = TargetDrag.Shift(x, y, startBox, start)
            return
        }
        val side = hover(x, y, tolPx)
        val pair = circles
        val start = target
        if (side == null || pair == null || start == null) return
        val c = if (side == Side.LEFT) pair.left else pair.right
        drag =
            if (onEdge(x, y, tolPx)) {
                TargetDrag.Resize(c.xPx, c.yPx, start)
            } else {
                TargetDrag.Move(x - c.xPx, y - c.yPx, start)
            }
    }

    fun pointerMove(
        x: Double,
        y: Double,
    ) {
        val d = drag
        val box = getBox()
        if (d == null || box == null) return
        when (d) {
            is TargetDrag.Shift -> moveBoxClamped(d.startBox, d.start, x - d.fromX, y - d.fromY)
            is TargetDrag.Resize -> setRadiusFrac(jsHypot(x - d.centerXPx, y - d.centerYPx) / (box.x2 - box.x1))
            is TargetDrag.Move -> {
                val widthPx = box.x2 - box.x1
                val heightPx = box.y2 - box.y1
                val cx = centerXPx(box)
                // Where the grabbed circle's center is now, as its distance from the center line (the other circle is
                // its mirror, so crossing the line just swaps the sides) and its height. The circles may not leave
                // the frame.
                // They may not touch each other either: the center line is at least a radius from each circle's center.
                val minDxPx = radiusFrac * widthPx
                val dxPx = min(max(abs(x - d.grabDx - cx), minDxPx), min(cx, max(0.0, frameWidthPx - cx)))
                val yPx = clamp(y - d.grabDy, 0.0, frameHeightPx)
                placeTarget(Target(dxPx / (widthPx / 2), (yPx - box.y1) / heightPx, radiusFrac))
            }
        }
    }

    /**
     * Shifts both circles by (dx, dy). The box moves with them as in a Shift-drag; where the frame stops the box
     * vertically (one made from throws often touches the top), the target moves on within it, so only the circle
     * centers limit the height. Sideways the box is the limit, since its center line is the targets'. Returns how far
     * the circles went, or null if they cannot be moved.
     */
    fun shift(
        dxPx: Double,
        dyPx: Double,
    ): Shifted? {
        val box = getBox()
        val t = target
        if (moveBox == null || box == null || t == null) return null
        val fromYPx = targetCircles(box, t).right.yPx
        val h = frameHeightPx
        val toYPx = if (h > 0) clamp(fromYPx + dyPx, min(0.0, fromYPx), max(h, fromYPx)) else fromYPx + dyPx
        moveBoxClamped(box, t, dxPx, dyPx)
        val after = getBox() ?: return null
        if (abs(targetCircles(after, t).right.yPx - toYPx) > SHIFT_EPS) {
            targetValue = t.copy(yFrac = (toYPx - after.y1) / (after.y2 - after.y1))
        }
        return Shifted(after.x1 - box.x1, toYPx - fromYPx)
    }

    /**
     * Puts the circles' centers at [xPx1] and [xPx2], both at the height [yPx] (the player held up balls there, SPEC
     * N13). The circles keep their radius in pixels, or shrink until they just touch. Returns false if they cannot be
     * placed.
     */
    fun centerOn(
        xPx1: Double,
        xPx2: Double,
        yPx: Double,
    ): Boolean {
        val box = getBox()
        if (moveBox == null || box == null || !(frameWidthPx > 0)) return false
        val cx = (xPx1 + xPx2) / 2
        val dxPx = abs(xPx1 - xPx2) / 2
        // The box's center line is the targets'. The box must fit in the frame around it, or the frame would cut off
        // one side. A box that was made narrow near a side gets wide again, since it limits how large a circle can be.
        val oldWidthPx = box.x2 - box.x1
        val widthPx = min(max(oldWidthPx, frameWidthPx / 2), 2 * min(cx, frameWidthPx - cx))
        if (widthPx < MIN_BOX_SIDE_PX) return false
        val radiusPx = min(radiusFrac * oldWidthPx, dxPx)
        moveBox.invoke(PatternBox(cx - widthPx / 2, box.y1, cx + widthPx / 2, box.y2))
        setRadiusFrac(radiusPx / widthPx)
        setTarget(Place(dxPx / (widthPx / 2), (clamp(yPx, 0.0, frameHeightPx) - box.y1) / (box.y2 - box.y1)))
        return true
    }

    private fun moveBoxClamped(
        b: PatternBox,
        t: Target,
        dxPx: Double,
        dyPx: Double,
    ) {
        val (left, right) = targetCircles(b, t)
        val w = frameWidthPx
        val h = frameHeightPx

        // The limits always allow no movement, even with a circle already outside the frame.
        fun within(
            v: Double,
            lo: Double,
            hi: Double,
        ): Double = clamp(v, min(lo, 0.0), max(hi, 0.0))
        val dx = if (w > 0) within(dxPx, max(-left.xPx, -b.x1), min(w - right.xPx, w - b.x2)) else dxPx
        val dy = if (h > 0) within(dyPx, max(-left.yPx, -b.y1), min(h - left.yPx, h - b.y2)) else dyPx
        moveBox?.invoke(PatternBox(b.x1 + dx, b.y1 + dy, b.x2 + dx, b.y2 + dy))
    }

    /** Ends the drag. Returns true if the target moved. */
    fun pointerUp(): Boolean {
        val d = drag
        drag = null
        if (d == null) return false
        if (d is TargetDrag.Shift) {
            val box = getBox()
            return box == null || box.x1 != d.startBox.x1 || box.y1 != d.startBox.y1
        }
        val t = targetValue
        return t == null || t.xFrac != d.start.xFrac || t.yFrac != d.start.yFrac || t.radiusFrac != d.start.radiusFrac
    }

    /** Abandons the drag: the target goes back to where it started. */
    fun cancel() {
        val d = drag
        if (d is TargetDrag.Shift) {
            moveBox?.invoke(d.startBox)
        } else if (d != null) {
            // A move keeps a radius set meanwhile (the slider); a resize puts its own change back.
            val keptRadiusFrac = if (d is TargetDrag.Resize) d.start.radiusFrac else radiusFrac
            placeTarget(d.start)
            setRadiusFrac(keptRadiusFrac)
        }
        drag = null
    }

    /** Where the target is, or null if it was never made or moved (reading it does not make the default). */
    val place: Place? get() = targetValue?.let { Place(it.xFrac, it.yFrac) }

    /** Sets the target's place directly (for a saved setup); the radius stays the slider's. */
    fun setTarget(place: Place) {
        if (!place.xFrac.isFinite() || !place.yFrac.isFinite()) return
        placeTarget(Target(max(place.xFrac, 2 * radiusFrac), place.yFrac, radiusFrac))
        drag = null
    }

    /**
     * Sets the radius (box widths), kept in the slider's range; fine before there is a box. The gap between the circles
     * stays as it was placed, so the centers move apart or together.
     */
    fun setRadiusFrac(newRadiusFrac: Double) {
        if (!newRadiusFrac.isFinite()) return
        radiusFrac = clamp(newRadiusFrac, MIN_RADIUS_FRAC, maxRadiusFrac)
        var maxXFrac = Double.POSITIVE_INFINITY
        val box = getBox()
        if (box != null && frameWidthPx > 0) {
            // The circles stay in the frame, so they can only grow as far as their centers can be pushed apart.
            val cx = centerXPx(box)
            val roomPx = min(cx, max(0.0, frameWidthPx - cx))
            radiusFrac = clamp(radiusFrac, MIN_RADIUS_FRAC, max(MIN_RADIUS_FRAC, roomPx / (box.x2 - box.x1)))
            maxXFrac = roomPx / ((box.x2 - box.x1) / 2)
        }
        val from = placed ?: return
        // The circles never overlap, even where the frame leaves no room for the gap.
        val xFrac = max(xFracForRadius(from, radiusFrac, maxXFrac), 2 * radiusFrac)
        targetValue = targetValue?.copy(xFrac = xFrac, radiusFrac = radiusFrac)
    }

    /** Puts the target back in the top corners of the box, keeping the radius. */
    fun reset() {
        val box = getBox() ?: return
        placeTarget(defaultTarget(box, radiusFrac))
        drag = null
    }

    /** Forgets the target and its radius, as if none was ever made (the app's reset; the web has no such button). */
    fun clear() {
        targetValue = null
        placed = null
        radiusFrac = DEFAULT_RADIUS_FRAC
        drag = null
    }

    private companion object {
        const val SHIFT_EPS = 1e-6
    }
}
