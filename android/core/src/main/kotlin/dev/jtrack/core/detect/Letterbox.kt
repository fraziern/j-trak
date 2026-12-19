package dev.jtrack.core.detect

import kotlin.math.floor
import kotlin.math.min

/**
 * How a source frame is fitted into the model's square input: scaled to fit (aspect kept), centered, the rest
 * padded with gray. Port of `src/detect/letterbox.ts`; same arithmetic as `training/smoke_test.py`.
 */
data class Letterbox(
    val sizePx: Int,
    /** Fit scale before rounding (informational): map boxes with [scaleX] and [scaleY], not this. */
    val scale: Double,
    /** Actual per-axis scales after rounding (scaledWidthPx / srcWidthPx etc.). */
    val scaleX: Double,
    val scaleY: Double,
    val scaledWidthPx: Int,
    val scaledHeightPx: Int,
    val padXPx: Int,
    val padYPx: Int,
)

/** Ultralytics' padding gray, 0 to 255. */
const val LETTERBOX_PAD_VALUE = 114

fun computeLetterbox(
    srcWidthPx: Int,
    srcHeightPx: Int,
    sizePx: Int,
): Letterbox {
    require(srcWidthPx > 0 && srcHeightPx > 0 && sizePx > 0) {
        "bad letterbox sizes ${srcWidthPx}x$srcHeightPx -> $sizePx"
    }
    val scale = min(sizePx.toDouble() / srcWidthPx, sizePx.toDouble() / srcHeightPx)
    val scaledWidthPx = roundHalfEven(srcWidthPx * scale)
    val scaledHeightPx = roundHalfEven(srcHeightPx * scale)
    return Letterbox(
        sizePx = sizePx,
        scale = scale,
        scaleX = scaledWidthPx.toDouble() / srcWidthPx,
        scaleY = scaledHeightPx.toDouble() / srcHeightPx,
        scaledWidthPx = scaledWidthPx,
        scaledHeightPx = scaledHeightPx,
        padXPx = floor((sizePx - scaledWidthPx) / 2.0).toInt(),
        padYPx = floor((sizePx - scaledHeightPx) / 2.0).toInt(),
    )
}

/** Python's round(): halves go to the even neighbor, so sizes match Ultralytics exactly. */
fun roundHalfEven(x: Double): Int {
    val floor = floor(x)
    val diff = x - floor
    val f = floor.toInt()
    return when {
        diff < 0.5 -> f
        diff > 0.5 -> f + 1
        f % 2 == 0 -> f
        else -> f + 1
    }
}

/** Model-input box to source (video) pixel box. */
fun inputToSource(
    box: Box,
    lb: Letterbox,
): Box =
    Box(
        (box.x1 - lb.padXPx) / lb.scaleX,
        (box.y1 - lb.padYPx) / lb.scaleY,
        (box.x2 - lb.padXPx) / lb.scaleX,
        (box.y2 - lb.padYPx) / lb.scaleY,
    )

/** Source (video) pixel box to model-input box; the inverse of [inputToSource]. */
fun sourceToInput(
    box: Box,
    lb: Letterbox,
): Box =
    Box(
        box.x1 * lb.scaleX + lb.padXPx,
        box.y1 * lb.scaleY + lb.padYPx,
        box.x2 * lb.scaleX + lb.padXPx,
        box.y2 * lb.scaleY + lb.padYPx,
    )
