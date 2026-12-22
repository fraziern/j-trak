package dev.jtrack.core.labeler

import dev.jtrack.core.detect.UNKNOWN_BALL_NAME
import dev.jtrack.core.detect.ballColorNames
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/*
 * Box editing for the ball labeler, a port of `src/labeler/boxEdit.ts` (same rules, same tests). Pure: coordinates
 * are video pixels, and the touch tolerance is the caller's.
 */

/** The ball colors, in the labeler's order (every ball id but 'unknown'). */
private val identityColors = ballColorNames.filter { it != UNKNOWN_BALL_NAME }

/** The original three-ball set. [fillMissingColor] only reasons about these. */
private val trioColors = listOf("red", "green", "blue")

/** Which part of a box a drag grabs. */
enum class Handle(
    val n: Boolean = false,
    val s: Boolean = false,
    val e: Boolean = false,
    val w: Boolean = false,
) {
    MOVE,
    N(n = true),
    S(s = true),
    E(e = true),
    W(w = true),
    NE(n = true, e = true),
    NW(n = true, w = true),
    SE(s = true, e = true),
    SW(s = true, w = true),
}

data class Hit(
    val index: Int,
    val handle: Handle,
)

/** Smallest box side kept, in video px (a click without a drag makes no box). */
const val MIN_BOX_SIDE_PX = 3.0

/** Orders corners so x1 < x2 and y1 < y2, and clamps the box to the frame. */
fun normalizeBox(
    box: LabelBox,
    widthPx: Double,
    heightPx: Double,
): LabelBox {
    fun clamp(
        v: Double,
        hi: Double,
    ) = min(max(v, 0.0), hi)
    return LabelBox(
        box.ball,
        clamp(min(box.x1, box.x2), widthPx),
        clamp(min(box.y1, box.y2), heightPx),
        clamp(max(box.x1, box.x2), widthPx),
        clamp(max(box.y1, box.y2), heightPx),
    )
}

fun isUsableBox(box: LabelBox): Boolean = box.x2 - box.x1 >= MIN_BOX_SIDE_PX && box.y2 - box.y1 >= MIN_BOX_SIDE_PX

private fun area(box: LabelBox) = (box.x2 - box.x1) * (box.y2 - box.y1)

/**
 * Finds what a pointer at (x, y) grabs. Edges and corners within tolPx (video px) win over the interior; the selected
 * box is checked first, then the smallest box containing the point, so a small ball box inside a larger one stays
 * reachable.
 */
fun hitTest(
    boxes: List<LabelBox>,
    x: Double,
    y: Double,
    tolPx: Double,
    selected: Int?,
): Hit? {
    val order =
        boxes.indices.sortedWith { a, b ->
            when {
                a == selected -> -1
                b == selected -> 1
                else -> area(boxes[a]).compareTo(area(boxes[b]))
            }
        }
    for (index in order) {
        val handle = handleAt(boxes[index], x, y, tolPx)
        if (handle != null) return Hit(index, handle)
    }
    return null
}

private fun handleAt(
    box: LabelBox,
    x: Double,
    y: Double,
    tolPx: Double,
): Handle? {
    val inReach = x >= box.x1 - tolPx && x <= box.x2 + tolPx && y >= box.y1 - tolPx && y <= box.y2 + tolPx
    if (!inReach) return null
    val n = abs(y - box.y1) <= tolPx
    val s = abs(y - box.y2) <= tolPx
    val w = abs(x - box.x1) <= tolPx
    val e = abs(x - box.x2) <= tolPx
    // On a tiny box both edges are within reach; take the nearer one.
    val ns =
        when {
            n && s -> if (abs(y - box.y1) <= abs(y - box.y2)) "N" else "S"
            n -> "N"
            s -> "S"
            else -> ""
        }
    val we =
        when {
            w && e -> if (abs(x - box.x1) <= abs(x - box.x2)) "W" else "E"
            w -> "W"
            e -> "E"
            else -> ""
        }
    val name = ns + we
    if (name.isEmpty()) {
        val inside = x >= box.x1 && x <= box.x2 && y >= box.y1 && y <= box.y2
        return if (inside) Handle.MOVE else null
    }
    return Handle.valueOf(name)
}

/** The box after dragging [handle] by (dx, dy) video px from [start]. Corners may cross. */
fun dragBox(
    start: LabelBox,
    handle: Handle,
    dx: Double,
    dy: Double,
    widthPx: Double,
    heightPx: Double,
): LabelBox {
    if (handle == Handle.MOVE) {
        // Keep the size; stop at the frame edges.
        val ddx = min(max(dx, -start.x1), widthPx - start.x2)
        val ddy = min(max(dy, -start.y1), heightPx - start.y2)
        return start.copy(x1 = start.x1 + ddx, x2 = start.x2 + ddx, y1 = start.y1 + ddy, y2 = start.y2 + ddy)
    }
    val box =
        start.copy(
            y1 = if (handle.n) start.y1 + dy else start.y1,
            y2 = if (handle.s) start.y2 + dy else start.y2,
            x1 = if (handle.w) start.x1 + dx else start.x1,
            x2 = if (handle.e) start.x2 + dx else start.x2,
        )
    return normalizeBox(box, widthPx, heightPx)
}

/**
 * After a box is deleted from an unaccepted frame: if exactly one box is 'unknown' and the others hold two different
 * colors of the red/green/blue set, it must be the missing one (each color is one ball), so it gets that color. Any
 * other mix, including frames with the other colors (where the missing one can't be known), is returned unchanged.
 */
fun fillMissingColor(boxes: List<LabelBox>): List<LabelBox> {
    val unknown = boxes.count { it.ball == UNKNOWN_BALL_NAME }
    val colors = boxes.filter { it.ball != UNKNOWN_BALL_NAME }.map { it.ball }.toSet()
    val missing = trioColors.filter { it !in colors }
    val oneMissing = unknown == 1 && boxes.size == TRIO && colors.size == 2 && missing.size == 1
    if (!oneMissing) return boxes.toList()
    return boxes.map { if (it.ball == UNKNOWN_BALL_NAME) it.copy(ball = missing[0]) else it }
}

/** The boxes after deleting box i. Frames not yet accepted also get [fillMissingColor]; accepted ones do not. */
fun removeBox(
    boxes: List<LabelBox>,
    i: Int,
    accepted: Boolean,
): List<LabelBox> {
    val rest = boxes.filterIndexed { j, _ -> j != i }
    return if (accepted) rest else fillMissingColor(rest)
}

/** The identity for a new box: the first color (red, green, blue, purple, ...) not yet in the frame. */
fun nextBallId(boxes: List<LabelBox>): String {
    val used = boxes.map { it.ball }.toSet()
    return identityColors.firstOrNull { it !in used } ?: UNKNOWN_BALL_NAME
}

/**
 * Suggested boxes for a new frame from the nearest accepted frames before it. With two frames, each ball keeps its
 * velocity (matched by identity; 'unknown' boxes are copied); with one, boxes are copied. Gaps over maxGapSec suggest
 * nothing: the balls have moved on.
 */
fun carryOver(
    prev: List<FrameLabel>,
    tSec: Double,
    widthPx: Double,
    heightPx: Double,
    maxGapSec: Double = DEFAULT_CARRY_GAP_SEC,
): List<LabelBox> {
    val a = prev.getOrNull(0) ?: return emptyList()
    val b = prev.getOrNull(1)
    if (tSec - a.tSec > maxGapSec || tSec <= a.tSec) return emptyList()
    return a.boxes
        .map { box ->
            val earlier =
                if (b == null ||
                    box.ball == UNKNOWN_BALL_NAME
                ) {
                    null
                } else {
                    b.boxes.firstOrNull { it.ball == box.ball }
                }
            if (b == null || earlier == null || a.tSec <= b.tSec) {
                box
            } else {
                val k = (tSec - a.tSec) / (a.tSec - b.tSec)
                val dx = (box.x1 + box.x2 - earlier.x1 - earlier.x2) / 2
                val dy = (box.y1 + box.y2 - earlier.y1 - earlier.y2) / 2
                dragBox(box, Handle.MOVE, dx * k, dy * k, widthPx, heightPx)
            }
        }.filter(::isUsableBox)
}

/** Both identities are known and differ, so they can't be the same ball. */
private fun conflicting(
    a: String,
    b: String,
) = a != UNKNOWN_BALL_NAME && b != UNKNOWN_BALL_NAME && a != b

private class Pair3(
    val i: Int,
    val j: Int,
    val d: Double,
)

/**
 * Combines model detections ([detected]: each with the ball the model named, or 'unknown') with the boxes already on
 * a frame. The rules are the web's `mergeDetections` (see its comment): three greedy nearest-first passes (same known
 * color within maxJumpPx; within the box's reach; within maxJumpPx), conflicting colors never match, unmatched boxes
 * stay, leftover detections are appended, and each color names one ball. Existing boxes keep their indices.
 */
fun mergeDetections(
    current: List<LabelBox>,
    detected: List<LabelBox>,
    maxJumpPx: Double,
    minReachPx: Double = DEFAULT_MIN_REACH_PX,
): List<LabelBox> {
    fun cx(b: LabelBox) = (b.x1 + b.x2) / 2

    fun cy(b: LabelBox) = (b.y1 + b.y2) / 2
    val matchOf = HashMap<Int, Int>() // current index -> detection index
    val claimed = HashSet<Int>()

    fun pass(
        maxPx: (LabelBox) -> Double,
        allowed: (LabelBox, LabelBox) -> Boolean,
    ) {
        val pairs = ArrayList<Pair3>()
        current.forEachIndexed { i, box ->
            if (i in matchOf) return@forEachIndexed
            detected.forEachIndexed { j, det ->
                if (j in claimed || conflicting(box.ball, det.ball) || !allowed(box, det)) return@forEachIndexed
                val d = hypot(cx(det) - cx(box), cy(det) - cy(box))
                if (d <= maxPx(box)) pairs.add(Pair3(i, j, d))
            }
        }
        pairs.sortBy { it.d } // stable, like Array.prototype.sort
        for (p in pairs) {
            if (p.i in matchOf || p.j in claimed) continue
            matchOf[p.i] = p.j
            claimed.add(p.j)
        }
    }
    pass({ maxJumpPx }) { box, det -> box.ball != UNKNOWN_BALL_NAME && box.ball == det.ball }
    pass({ box -> max(minReachPx, 2 * max(box.x2 - box.x1, box.y2 - box.y1)) }) { _, _ -> true }
    pass({ maxJumpPx }) { _, _ -> true }
    val used = current.map { it.ball }.toMutableSet()

    fun colorFor(ball: String): String {
        if (ball == UNKNOWN_BALL_NAME || ball in used) return UNKNOWN_BALL_NAME
        used.add(ball)
        return ball
    }
    val merged =
        current
            .mapIndexed { i, box ->
                val det = matchOf[i]?.let { detected[it] }
                if (det == null) {
                    box
                } else {
                    LabelBox(
                        if (box.ball ==
                            UNKNOWN_BALL_NAME
                        ) {
                            colorFor(det.ball)
                        } else {
                            box.ball
                        },
                        det.x1,
                        det.y1,
                        det.x2,
                        det.y2,
                    )
                }
            }.toMutableList()
    detected.forEachIndexed { j, det ->
        if (j !in claimed) merged.add(det.copy(ball = colorFor(det.ball)))
    }
    return merged
}

private const val TRIO = 3
private const val DEFAULT_CARRY_GAP_SEC = 0.25
private const val DEFAULT_MIN_REACH_PX = 60.0
