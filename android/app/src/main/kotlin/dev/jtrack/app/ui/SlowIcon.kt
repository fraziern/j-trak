package dev.jtrack.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The slow icon's size at the normal text size: readable at 2 m, as the round's clock is. */
internal val SLOW_ICON_SIZE = 72.dp

/** Detection is slow: a yellow gauge with its needle in the low third, for a round, when text is too far away to read. */
@Composable
internal fun SlowIcon(
    size: Dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.size(size).semantics { contentDescription = "Tracking is slow" }) {
        val side = this.size.minDimension
        val radius = side * RADIUS_FRAC
        val center = Offset(side / 2, side * CENTER_Y_FRAC)
        val stroke = side * STROKE_FRAC
        val corner = Offset(center.x - radius, center.y - radius)
        val box = Size(radius * 2, radius * 2)

        fun arc(
            color: Color,
            startDeg: Float,
            sweepDeg: Float,
        ) = drawArc(color, startDeg, sweepDeg, useCenter = false, topLeft = corner, size = box, style = Stroke(stroke))
        arc(Color.Yellow, GAUGE_START_DEG, LOW_SWEEP_DEG)
        arc(Color.Yellow.copy(alpha = REST_ALPHA), GAUGE_START_DEG + LOW_SWEEP_DEG + GAP_DEG, GAUGE_SWEEP_DEG - LOW_SWEEP_DEG - GAP_DEG)
        val needle = (GAUGE_START_DEG + LOW_SWEEP_DEG / 2) * PI.toFloat() / 180f
        val tip = Offset(center.x + cos(needle) * radius * NEEDLE_FRAC, center.y + sin(needle) * radius * NEEDLE_FRAC)
        drawLine(Color.Yellow, center, tip, stroke, StrokeCap.Round)
        drawCircle(Color.Yellow, stroke * HUB_FRAC, center)
    }
}

// Shares of the icon's side, and angles clockwise from the right as Compose draws them.
private const val RADIUS_FRAC = 0.42f
private const val CENTER_Y_FRAC = 0.56f
private const val STROKE_FRAC = 0.12f
private const val NEEDLE_FRAC = 0.62f
private const val HUB_FRAC = 0.85f
private const val GAUGE_START_DEG = 160f
private const val GAUGE_SWEEP_DEG = 220f
private const val LOW_SWEEP_DEG = 65f
private const val GAP_DEG = 8f
private const val REST_ALPHA = 0.4f
