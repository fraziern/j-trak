package dev.jtrack.app.ui

import android.graphics.Canvas.VertexMode
import android.graphics.Paint
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import dev.jtrack.core.game.ColoredRibbon
import dev.jtrack.core.game.FadingRibbon
import dev.jtrack.core.game.Hsl
import dev.jtrack.core.game.Pt
import dev.jtrack.core.game.TrailDot
import dev.jtrack.core.game.TrailMark
import android.graphics.BlendMode as NativeBlendMode

/** Draws the trails' [marks]; [at] turns video pixels into the canvas's and [scale] is canvas pixels per video pixel. */
internal fun DrawScope.drawTrails(
    marks: List<TrailMark>,
    scale: Float,
    at: (Pt) -> Offset,
) {
    for (m in marks) {
        val blend = if (m.additive) BlendMode.Plus else BlendMode.SrcOver
        when (m) {
            is FadingRibbon -> drawFading(m, blend, scale, at)
            is TrailDot -> drawCircle(m.color.toColor(), (m.radiusPx * scale).toFloat(), at(m.center), blendMode = blend)
            is ColoredRibbon ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) drawColored(m, at) else drawPieces(m, at)
        }
    }
}

private fun Hsl.toColor(alphaTimes: Float = 1f): Color =
    Color.hsl(hueDeg.toFloat().coerceIn(0f, 360f), saturation.toFloat(), lightness.toFloat(), alpha.toFloat() * alphaTimes)

private fun DrawScope.drawFading(
    m: FadingRibbon,
    blend: BlendMode,
    scale: Float,
    at: (Pt) -> Offset,
) {
    val path = outline(m.ribbon.left + m.ribbon.right.asReversed(), at)

    fun fade(alphaTimes: Float) =
        Brush.linearGradient(listOf(m.color.toColor(0f), m.color.toColor(alphaTimes)), start = at(m.tail), end = at(m.head))
    if (m.glowPx > 0) {
        // A soft edge stands in for the web's glow, which would need a blur per ball and frame.
        val width = (m.glowPx * scale * GLOW_WIDTH).toFloat()
        drawPath(path, fade(GLOW_ALPHA), style = Stroke(width, join = StrokeJoin.Round), blendMode = blend)
    }
    drawPath(path, fade(1f), blendMode = blend)
}

private fun outline(
    points: List<Pt>,
    at: (Pt) -> Offset,
): Path {
    val path = Path()
    points.forEachIndexed { i, p ->
        val o = at(p)
        if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
    }
    path.close()
    return path
}

/** The whole ribbon in one call, two triangles a piece: a path for each piece would be hundreds of them a frame. */
@RequiresApi(Build.VERSION_CODES.Q)
private fun DrawScope.drawColored(
    m: ColoredRibbon,
    at: (Pt) -> Offset,
) {
    val left = m.ribbon.left.map(at)
    val right = m.ribbon.right.map(at)
    val xy = FloatArray(m.colors.size * VERTICES * 2)
    val colors = IntArray(m.colors.size * VERTICES)
    m.colors.forEachIndexed { i, c ->
        val argb = c.toColor().toArgb()
        listOf(left[i], left[i + 1], right[i], right[i], left[i + 1], right[i + 1]).forEachIndexed { k, o ->
            val v = i * VERTICES + k
            xy[2 * v] = o.x
            xy[2 * v + 1] = o.y
            colors[v] = argb
        }
    }
    val paint =
        Paint().apply {
            color = android.graphics.Color.WHITE
            blendMode = NativeBlendMode.PLUS
        }
    drawContext.canvas.nativeCanvas.drawVertices(VertexMode.TRIANGLES, xy.size, xy, 0, null, 0, colors, 0, null, 0, 0, paint)
}

/** The same before Android 10, whose hardware canvas has no drawVertices. */
private fun DrawScope.drawPieces(
    m: ColoredRibbon,
    at: (Pt) -> Offset,
) {
    val (left, right) = m.ribbon.left to m.ribbon.right
    m.colors.forEachIndexed { i, c ->
        val piece = outline(listOf(left[i], left[i + 1], right[i + 1], right[i]), at)
        drawPath(piece, c.toColor(), blendMode = BlendMode.Plus)
    }
}

private const val VERTICES = 6
private const val GLOW_ALPHA = 0.33f

/** The glow's stroke, as a share of the web's blur radius. */
private const val GLOW_WIDTH = 0.8
