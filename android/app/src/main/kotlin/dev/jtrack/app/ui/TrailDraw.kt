package dev.jtrack.app.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import dev.jtrack.core.game.FadingRibbon
import dev.jtrack.core.game.Hsl
import dev.jtrack.core.game.Pt
import dev.jtrack.core.game.TrailDot
import dev.jtrack.core.game.TrailMark

/** Draws the trails' [marks]; [at] turns video pixels into the canvas's and [scale] is canvas pixels per video pixel. */
internal fun DrawScope.drawTrails(
    marks: List<TrailMark>,
    scale: Float,
    at: (Pt) -> Offset,
) {
    for (m in marks) {
        when (m) {
            is FadingRibbon -> drawFading(m, scale, at)
            is TrailDot -> drawCircle(m.color.toColor(), (m.radiusPx * scale).toFloat(), at(m.center))
        }
    }
}

private fun Hsl.toColor(alphaTimes: Float = 1f): Color =
    Color.hsl(hueDeg.toFloat().coerceIn(0f, 360f), saturation.toFloat(), lightness.toFloat(), alpha.toFloat() * alphaTimes)

private fun DrawScope.drawFading(
    m: FadingRibbon,
    scale: Float,
    at: (Pt) -> Offset,
) {
    val blend = if (m.additive) BlendMode.Plus else BlendMode.SrcOver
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

private const val GLOW_ALPHA = 0.33f

/** The glow's stroke, as a share of the web's blur radius. */
private const val GLOW_WIDTH = 0.8
