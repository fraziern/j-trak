package dev.jtrack.core.game

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The pattern box: the rectangle the juggler marks around the pattern, which the targets are placed against. Port of
 * `src/game/patternBox.ts`. Pure: no clock. Everything is in unmirrored video pixels; mirroring is a display transform.
 */
data class PatternBox(
    val x1: Double,
    val y1: Double,
    val x2: Double,
    val y2: Double,
)

/** Which part of the box a drag grabs. */
enum class Handle(
    val code: String,
) {
    MOVE("move"),
    N("n"),
    S("s"),
    E("e"),
    W("w"),
    NE("ne"),
    NW("nw"),
    SE("se"),
    SW("sw"),
    ;

    companion object {
        fun fromCode(code: String): Handle = entries.first { it.code == code }
    }
}

/** A frame size in video pixels. */
data class FrameSize(
    val widthPx: Double,
    val heightPx: Double,
)

/** Smallest box side kept, in video px: a click without a drag makes no box. */
const val MIN_BOX_SIDE_PX = 8.0

private fun clampTo(
    v: Double,
    maxV: Double,
): Double = min(max(v, 0.0), maxV)

/** Orders the corners so x1 < x2 and y1 < y2, and clamps the box to the frame. */
fun normalizeBox(
    box: PatternBox,
    widthPx: Double,
    heightPx: Double,
): PatternBox =
    PatternBox(
        clampTo(min(box.x1, box.x2), widthPx),
        clampTo(min(box.y1, box.y2), heightPx),
        clampTo(max(box.x1, box.x2), widthPx),
        clampTo(max(box.y1, box.y2), heightPx),
    )

fun isUsableBox(box: PatternBox): Boolean = box.x2 - box.x1 >= MIN_BOX_SIDE_PX && box.y2 - box.y1 >= MIN_BOX_SIDE_PX

/** The x of the box's vertical center line: the targets are symmetrical about it. */
fun centerXPx(box: PatternBox): Double = (box.x1 + box.x2) / 2

/**
 * What a pointer at (x, y) grabs: an edge or corner within [tolPx] (video px) wins over the inside, which moves the
 * box. Null when the pointer is outside the box and its reach.
 */
fun hitTest(
    box: PatternBox,
    x: Double,
    y: Double,
    tolPx: Double,
): Handle? {
    val outOfReachX = x < box.x1 - tolPx || x > box.x2 + tolPx
    val outOfReachY = y < box.y1 - tolPx || y > box.y2 + tolPx
    if (outOfReachX || outOfReachY) return null
    val n = abs(y - box.y1) <= tolPx
    val s = abs(y - box.y2) <= tolPx
    val w = abs(x - box.x1) <= tolPx
    val e = abs(x - box.x2) <= tolPx
    // On a tiny box both edges are within reach: take the nearer one.
    val ns =
        when {
            n && s -> if (abs(y - box.y1) <= abs(y - box.y2)) "n" else "s"
            n -> "n"
            s -> "s"
            else -> ""
        }
    val we =
        when {
            w && e -> if (abs(x - box.x1) <= abs(x - box.x2)) "w" else "e"
            w -> "w"
            e -> "e"
            else -> ""
        }
    val name = ns + we
    if (name == "") {
        val inside = x >= box.x1 && x <= box.x2 && y >= box.y1 && y <= box.y2
        return if (inside) Handle.MOVE else null
    }
    return Handle.fromCode(name)
}

/**
 * The box after dragging [handle] by (dx, dy) video px from [start]. A move keeps the size and stops at the frame
 * edges; a resize may drag an edge past its opposite (the corners swap) and stops at the frame edges. A result smaller
 * than [MIN_BOX_SIDE_PX] is refused (the start box).
 */
fun dragBox(
    start: PatternBox,
    handle: Handle,
    dx: Double,
    dy: Double,
    widthPx: Double,
    heightPx: Double,
): PatternBox {
    if (handle == Handle.MOVE) {
        val ddx = min(max(dx, -start.x1), widthPx - start.x2)
        val ddy = min(max(dy, -start.y1), heightPx - start.y2)
        return PatternBox(start.x1 + ddx, start.y1 + ddy, start.x2 + ddx, start.y2 + ddy)
    }
    var x1 = start.x1
    var y1 = start.y1
    var x2 = start.x2
    var y2 = start.y2
    if ('n' in handle.code) y1 += dy
    if ('s' in handle.code) y2 += dy
    if ('w' in handle.code) x1 += dx
    if ('e' in handle.code) x2 += dx
    val result = normalizeBox(PatternBox(x1, y1, x2, y2), widthPx, heightPx)
    return if (isUsableBox(result)) result else start
}

/** The box moved to another frame size, keeping its place relative to the frame. */
fun scaleBox(
    box: PatternBox,
    from: FrameSize,
    to: FrameSize,
): PatternBox {
    val sx = to.widthPx / from.widthPx
    val sy = to.heightPx / from.heightPx
    return PatternBox(box.x1 * sx, box.y1 * sy, box.x2 * sx, box.y2 * sy)
}

private sealed interface BoxDrag {
    class Edit(
        val handle: Handle,
        val start: PatternBox,
        val fromX: Double,
        val fromY: Double,
    ) : BoxDrag

    class Draw(
        val fromX: Double,
        val fromY: Double,
    ) : BoxDrag
}

/**
 * Holds the box and turns pointer events (already converted to video pixels) into edits: drag in empty space to draw a
 * box, drag an edge or corner to resize it, drag the inside to move it. Keeps the box across a source switch, scaling
 * it when the new source's frame has another size.
 */
class PatternBoxEditor {
    /** The committed box, or null. */
    var box: PatternBox? = null
        private set
    private var draft: PatternBox? = null
    private var drag: BoxDrag? = null
    private var frameWidthPx = 0.0
    private var frameHeightPx = 0.0

    /** What to draw: the box being drawn if there is one, else the committed box. */
    val displayBox: PatternBox? get() = draft ?: box

    val dragging: Boolean get() = drag != null

    /** The frame the box is in; zero until [setFrame] has been called. */
    val frameSize: FrameSize get() = FrameSize(frameWidthPx, frameHeightPx)

    /**
     * The frame the pointer coordinates are in. When it changes (another source, or a camera that changed resolution)
     * the box keeps its place relative to the frame; a drag in progress ends.
     */
    fun setFrame(
        widthPx: Double,
        heightPx: Double,
    ) {
        if (!(widthPx > 0) || !(heightPx > 0)) return
        if (widthPx == frameWidthPx && heightPx == frameHeightPx) return
        val current = box
        if (current != null && frameWidthPx > 0 && frameHeightPx > 0) {
            box = scaleBox(current, FrameSize(frameWidthPx, frameHeightPx), FrameSize(widthPx, heightPx))
        }
        drag = null
        draft = null
        frameWidthPx = widthPx
        frameHeightPx = heightPx
    }

    /** What a pointer at (x, y) would grab, for the cursor. Null over empty space. */
    fun hover(
        x: Double,
        y: Double,
        tolPx: Double,
    ): Handle? = box?.let { hitTest(it, x, y, tolPx) }

    /** Starts a drag at (x, y): on the box it resizes or moves it, elsewhere it draws a new one. */
    fun pointerDown(
        x: Double,
        y: Double,
        tolPx: Double,
    ) {
        if (frameWidthPx == 0.0) return
        val handle = hover(x, y, tolPx)
        val current = box
        drag = if (handle != null && current != null) BoxDrag.Edit(handle, current, x, y) else BoxDrag.Draw(x, y)
    }

    fun pointerMove(
        x: Double,
        y: Double,
    ) {
        when (val d = drag) {
            null -> return
            is BoxDrag.Edit ->
                box = dragBox(d.start, d.handle, x - d.fromX, y - d.fromY, frameWidthPx, frameHeightPx)
            is BoxDrag.Draw -> {
                val next = normalizeBox(PatternBox(d.fromX, d.fromY, x, y), frameWidthPx, frameHeightPx)
                draft = if (isUsableBox(next)) next else null
            }
        }
    }

    /** Ends the drag. A drawn box replaces the old one only if it is big enough. Returns true if the box changed. */
    fun pointerUp(): Boolean {
        val d = drag
        drag = null
        if (d == null) return false
        if (d is BoxDrag.Edit) return box != d.start
        val next = draft
        draft = null
        if (next == null) return false
        box = next
        return true
    }

    /** Abandons the drag (Escape): an edit goes back to where it started, a drawn box is dropped. */
    fun cancel() {
        val d = drag
        if (d is BoxDrag.Edit) box = d.start
        drag = null
        draft = null
    }

    /** Removes the box. */
    fun clear() {
        box = null
        draft = null
        drag = null
    }

    /** Sets the box directly (for a saved setup), clamped to the frame. */
    fun setBox(newBox: PatternBox) {
        val normalized = if (frameWidthPx > 0) normalizeBox(newBox, frameWidthPx, frameHeightPx) else newBox
        box = if (isUsableBox(normalized)) normalized else null
    }
}
