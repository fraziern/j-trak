package dev.jtrack.app.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** A target as it is on the screen, in the picture's canvas pixels. */
internal data class ScreenCircle(
    val center: Offset,
    val radiusPx: Float,
)

/** What the tutorial draws on the picture, and what its labels keep clear of (canvas pixels). */
internal class TutorialMarks(
    /** Edit targets is on in the tutorial: the drags are explained on the circles. */
    val handles: Boolean,
    val textScale: Float,
    val measurer: TextMeasurer,
    val avoid: () -> List<Rect>,
)

/** Where Suggest targets would put the two targets: dashed, and white because they are not there yet. */
internal fun DrawScope.drawSuggestion(circles: List<ScreenCircle>) {
    val dashes = PathEffect.dashPathEffect(floatArrayOf(9.dp.toPx(), 8.dp.toPx()))
    for (c in circles) {
        for ((color, width) in OUTLINED) {
            drawCircle(color, c.radiusPx, c.center, style = Stroke(width.toPx(), cap = StrokeCap.Round, pathEffect = dashes))
        }
    }
}

/** Where a label goes, and where the arrows it explains do. */
internal data class PlacedLabel(
    val text: Rect,
    val arrows: Offset,
    /** The arrows' direction for a resize, in radians; 0 points right. */
    val angle: Float = 0f,
)

internal class HandleLayout(
    val move: PlacedLabel,
    val resize: PlacedLabel,
    val both: PlacedLabel,
    /** Every label has a free place. */
    val fits: Boolean,
)

/**
 * The three drags' labels: moving a circle (arrows in the left one's middle), resizing it (arrows on the right one's
 * edge) and moving both by a drag beside them. Each takes the first of its places that is inside [bounds] and clear of
 * [avoid], the circles where it must be outside them, and the labels before it; with none free, its first place, pushed
 * into [bounds]. [arrowPx]: half the length of the arrows; [gapPx]: between things.
 */
@Suppress("LongParameterList")
internal fun layOutHandles(
    left: ScreenCircle,
    right: ScreenCircle,
    moveSize: Size,
    resizeSize: Size,
    bothSize: Size,
    bounds: Rect,
    avoid: List<Rect>,
    arrowPx: Float,
    gapPx: Float,
): HandleLayout {
    val taken = avoid.toMutableList()
    val circles = listOf(left, right)
    var fits = true

    fun pick(
        places: List<PlacedLabel>,
        outside: Boolean,
    ): PlacedLabel {
        val free =
            places.firstOrNull { p ->
                val area = if (outside) p.text.with(p.arrows, arrowPx) else p.text
                area.isIn(bounds) && taken.none { it.overlaps(area) } && (!outside || circles.none { it.touches(area) })
            }
        if (free == null) fits = false
        val chosen = free ?: places.first().let { it.copy(text = it.text.pushedInto(bounds)) }
        taken += chosen.text
        return chosen
    }

    val under = Rect(Offset(left.center.x - moveSize.width / 2, left.center.y + arrowPx + gapPx / 2), moveSize)
    val farCorner = Offset(moveSize.width / 2, under.bottom - left.center.y).getDistance()
    val beside = Rect(Offset(left.center.x - left.radiusPx - gapPx - moveSize.width, left.center.y - moveSize.height / 2), moveSize)
    val above = Rect(Offset(left.center.x - moveSize.width / 2, left.center.y - left.radiusPx - gapPx - moveSize.height), moveSize)
    val below = Rect(Offset(above.left, left.center.y + left.radiusPx + gapPx), moveSize)
    // In the circle if it is big enough.
    val movePlaces = (if (farCorner < left.radiusPx - gapPx / 2) listOf(under) else emptyList()) + listOf(beside, above, below)
    val move = pick(movePlaces.map { PlacedLabel(it, left.center) }, outside = false)

    val resize =
        pick(
            RESIZE_ANGLES_DEG.map { deg ->
                val a = Math.toRadians(deg.toDouble()).toFloat()
                val out = Offset(cos(a), sin(a))
                val edge = right.center + out * right.radiusPx
                // The label's nearest side or corner is a gap past the arrow's tip.
                val tip = edge + out * (arrowPx + gapPx)
                val x = if (abs(out.x) < SMALL) tip.x - resizeSize.width / 2 else tip.x
                val y = tip.y - resizeSize.height * (1 - out.y) / 2
                PlacedLabel(Rect(Offset(x, y), resizeSize), edge, a)
            },
            outside = false,
        )
    taken += Rect(resize.arrows, arrowPx)

    // The arrows stand over the label, both beside the circles, where such a drag starts.
    val blockHeight = arrowPx * 2 + gapPx / 2 + bothSize.height
    val middleX = (left.center.x + right.center.x) / 2
    val top = minOf(left.center.y - left.radiusPx, right.center.y - right.radiusPx)
    val bottom = maxOf(left.center.y + left.radiusPx, right.center.y + right.radiusPx)
    val half = bothSize.width / 2
    val both =
        pick(
            listOf(
                Offset(middleX, bottom + gapPx),
                Offset(middleX, top - gapPx - blockHeight),
                Offset(middleX, bottom + gapPx * 2 + blockHeight), // under another label
                Offset(left.center.x - left.radiusPx - gapPx - half, bottom - blockHeight),
                Offset(right.center.x + right.radiusPx + gapPx + half, bottom - blockHeight),
                Offset(bounds.left + half, bounds.bottom - blockHeight),
                Offset(bounds.right - half, bounds.bottom - blockHeight),
                Offset(bounds.left + half, bounds.top),
                Offset(bounds.right - half, bounds.top),
            ).map { at ->
                val text = Rect(Offset(at.x - half, at.y + blockHeight - bothSize.height), bothSize)
                PlacedLabel(text, Offset(at.x, at.y + arrowPx))
            },
            outside = true,
        )
    return HandleLayout(move, resize, both, fits)
}

private val RESIZE_ANGLES_DEG = listOf(0, 45, -45, 90, -90)
private const val SMALL = 0.01f

private fun Rect.with(
    center: Offset,
    halfPx: Float,
) = Rect(minOf(left, center.x - halfPx), minOf(top, center.y - halfPx), maxOf(right, center.x + halfPx), maxOf(bottom, center.y + halfPx))

private fun Rect.isIn(o: Rect) = left >= o.left && top >= o.top && right <= o.right && bottom <= o.bottom

private fun Rect.pushedInto(o: Rect): Rect {
    val x = left.coerceAtMost(o.right - width).coerceAtLeast(o.left)
    val y = top.coerceAtMost(o.bottom - height).coerceAtLeast(o.top)
    return Rect(Offset(x, y), size)
}

private fun ScreenCircle.touches(r: Rect): Boolean {
    val nearest = Offset(center.x.coerceIn(r.left, r.right), center.y.coerceIn(r.top, r.bottom))
    return (nearest - center).getDistance() < radiusPx
}

/** The three drags of Edit targets, shown where they start. */
internal fun DrawScope.drawHandles(
    left: ScreenCircle,
    right: ScreenCircle,
    marks: TutorialMarks,
) {
    val arrow = ARROW.toPx()
    val avoid = marks.avoid()

    fun layOutAt(textScale: Float): Pair<List<TextLayoutResult>, HandleLayout> {
        val style = TextStyle(color = Color.White, fontSize = LABEL_SP.sp * textScale, fontWeight = FontWeight.Bold)
        val texts =
            listOf(
                "Drag to move",
                "Drag the edge\nto resize",
                "Drag outside to move both",
            ).map { marks.measurer.measure(it, style) }
        val (move, resize, both) = texts.map { it.sizePx() }
        val bounds = Rect(Offset.Zero, size).deflate(8.dp.toPx())
        return texts to layOutHandles(left, right, move, resize, both, bounds, avoid, arrow, 8.dp.toPx())
    }

    // Large text may leave no room for all three: then a smaller size, down to the normal one, before labels overlap.
    var scale = marks.textScale
    var laidOut = layOutAt(scale)
    while (!laidOut.second.fits && scale > 1f) {
        scale = maxOf(1f, scale - SCALE_STEP)
        laidOut = layOutAt(scale)
    }
    val (texts, at) = laidOut
    val (move, resize, both) = texts
    drawArrows(at.move.arrows, arrow, 0f, 2)
    drawArrows(at.resize.arrows, arrow, at.resize.angle, 1)
    drawArrows(at.both.arrows, arrow, 0f, 2)
    drawOutlined(move, at.move.text.topLeft)
    drawOutlined(resize, at.resize.text.topLeft)
    drawOutlined(both, at.both.text.topLeft)
}

private fun TextLayoutResult.sizePx() = Size(size.width.toFloat(), size.height.toFloat())

/** White with a dark outline, like the clock and score. */
private fun DrawScope.drawOutlined(
    text: TextLayoutResult,
    at: Offset,
) {
    drawText(text, Color.Black, at, drawStyle = Stroke(3.dp.toPx(), join = StrokeJoin.Round))
    drawText(text, Color.White, at, drawStyle = Fill)
}

/** [axes] double arrows (1, or 2 for a cross) through [center], the first one turned by [angle]. */
private fun DrawScope.drawArrows(
    center: Offset,
    halfPx: Float,
    angle: Float,
    axes: Int,
) {
    val head = halfPx * 0.36f
    for ((color, width) in OUTLINED) {
        repeat(axes) { i ->
            val a = angle + i * (Math.PI / 2).toFloat()
            val along = Offset(cos(a), sin(a))
            val across = Offset(-along.y, along.x)
            drawLine(color, center - along * halfPx, center + along * halfPx, width.toPx(), StrokeCap.Round)
            for (end in listOf(-1f, 1f)) {
                val tip = center + along * (halfPx * end)
                for (side in listOf(-1f, 1f)) {
                    drawLine(color, tip, tip - along * (head * end) + across * (head * side), width.toPx(), StrokeCap.Round)
                }
            }
        }
    }
}

/** A dark line under a white one, to be seen on any picture. */
private val OUTLINED = listOf(Color.Black to 5.dp, Color.White to 2.5.dp)
private val ARROW = 14.dp
private const val LABEL_SP = 16f
private const val SCALE_STEP = 0.2f
