package dev.jtrack.app.ui.dashboard

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.jtrack.core.game.Chart
import dev.jtrack.core.game.Period
import dev.jtrack.core.game.RoundDetail
import dev.jtrack.core.game.RuleKind
import dev.jtrack.core.game.STOP_SEC
import dev.jtrack.core.game.SeriesKind
import dev.jtrack.core.game.SeriesLine
import dev.jtrack.core.game.SeriesPoint
import dev.jtrack.core.game.SeriesSplit
import dev.jtrack.core.game.Side
import dev.jtrack.core.game.dropPeriods
import dev.jtrack.core.game.formatClock
import dev.jtrack.core.game.offsetCharts
import dev.jtrack.core.game.screenSide
import dev.jtrack.core.game.tempoChart
import dev.jtrack.core.game.tempoOf
import dev.jtrack.core.game.timeTicks
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

private val MUTED = Color(0xFFB8B8C4)
private val TOUCH_MIN_DP = 48.dp
private val PLOT_PAD_LEFT = 44.dp
private val PLOT_PAD_RIGHT = 12.dp
private val PLOT_PAD_TOP = 6.dp
private val PLOT_PAD_BOTTOM = 6.dp
private val AXIS_HEIGHT = 18.dp
private val CHART_HEIGHT = 150.dp

/** The shortest stretch of the round the axis can zoom to, in seconds. */
private const val MIN_SPAN_SEC = 2.0
private const val PICK_REACH_DP = 28f
private const val ZOOM_STEP = 2.0
private const val FULL_EPS = 1e-6

private fun colorOf(kind: SeriesKind) =
    when (kind) {
        SeriesKind.LEFT -> Color(0xFFA77BF0)
        SeriesKind.RIGHT -> Color(0xFFE6B422)
        SeriesKind.UP -> Color(0xFF3987E5)
        SeriesKind.OUT -> Color(0xFFD95926)
        SeriesKind.BPM -> Color(0xFF199E70)
    }

/** The part of the round the charts show, in seconds; one for all of them. */
private class TimeWindow(
    val fullSec: Double,
) {
    var fromSec by mutableFloatStateOf(0f)
    var toSec by mutableFloatStateOf(fullSec.toFloat())
    val spanSec get() = toSec - fromSec
    val zoomed get() = spanSec < fullSec - FULL_EPS

    fun reset() {
        fromSec = 0f
        toSec = fullSec.toFloat()
    }

    /** Zooms by [factor] (above 1 zooms in) keeping the time at [anchorFrac] (0 to 1 across the plot) in place. */
    fun zoom(
        factor: Double,
        anchorFrac: Double,
    ) {
        val minSpan = min(MIN_SPAN_SEC, fullSec)
        val newSpan = (spanSec / factor).coerceIn(minSpan, fullSec)
        val anchor = fromSec + anchorFrac * spanSec
        moveTo(anchor - anchorFrac * newSpan, newSpan)
    }

    /** Shifts the window by [fraction] of its width (positive: later). */
    fun pan(fraction: Double) = moveTo(fromSec + fraction * spanSec, spanSec.toDouble())

    private fun moveTo(
        from: Double,
        span: Double,
    ) {
        val start = from.coerceIn(0.0, max(0.0, fullSec - span))
        fromSec = start.toFloat()
        toSec = (start + span).toFloat()
    }
}

/**
 * The time series of the round (Android SPEC N7): each circle's offsets from its target center, split by direction
 * or by side, and the tempo, on one time axis that two fingers zoom and one finger pans once zoomed. A tap on a mark
 * says what it is.
 */
@Composable
fun SeriesCharts(
    detail: RoundDetail,
    textScale: Float,
    modifier: Modifier = Modifier,
) {
    val endSec = max(1.0, max(detail.endSec, detail.throws.maxOfOrNull { it.tSec } ?: 0.0))
    val times = remember(detail) { detail.throws.map { it.tSec } }
    val drops = remember(detail) { dropPeriods(times, endSec, STOP_SEC) }
    var split by remember { mutableStateOf(SeriesSplit.DIRECTION) }
    val window = remember(detail) { TimeWindow(endSec) }
    var readout by remember(detail, split) { mutableStateOf<String?>(null) }
    val charts =
        remember(detail, split) {
            val sides = listOf(screenSide(Side.LEFT, detail.mirrored), screenSide(Side.RIGHT, detail.mirrored))
            offsetCharts(detail.throws, sides, drops, split) + tempoChart(tempoOf(detail.throws), detail.metronomeBpm)
        }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            for ((value, label) in listOf(SeriesSplit.DIRECTION to "Direction", SeriesSplit.SIDE to "Side")) {
                FilterChip(
                    selected = split == value,
                    onClick = { split = value },
                    label = { Text(label, fontSize = 15.sp * textScale) },
                    modifier = Modifier.heightIn(min = TOUCH_MIN_DP),
                )
            }
            ZoomButtons(window, textScale)
        }
        Legend(split, textScale)
        charts.forEachIndexed { i, chart ->
            ChartView(chart, window, times, drops, i == charts.lastIndex, textScale) { readout = it }
        }
        Text(
            readout ?: "Pinch to zoom the time, drag to move, double tap to reset. Tap a mark for its details.",
            color = if (readout == null) MUTED else Color.White,
            fontSize = 14.sp * textScale,
            modifier = Modifier.heightIn(min = TOUCH_MIN_DP),
        )
        Text(
            "units: target radii; dashed lines are \u00b11; upright lines are peaks; shaded: stops/drops ($STOP_SEC s+ without a throw)",
            color = MUTED,
            fontSize = 12.sp * textScale,
        )
    }
}

/** Buttons that do what the pinch does, for anyone who cannot pinch. */
@Composable
private fun ZoomButtons(
    window: TimeWindow,
    textScale: Float,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(
            onClick = { window.zoom(ZOOM_STEP, 0.5) },
            modifier = Modifier.heightIn(min = TOUCH_MIN_DP).semantics { contentDescription = "Zoom in on the time axis" },
        ) { Text("Zoom +", fontSize = 15.sp * textScale) }
        TextButton(
            onClick = { window.zoom(1 / ZOOM_STEP, 0.5) },
            enabled = window.zoomed,
            modifier = Modifier.heightIn(min = TOUCH_MIN_DP).semantics { contentDescription = "Zoom out on the time axis" },
        ) { Text("Zoom \u2212", fontSize = 15.sp * textScale) }
        TextButton(
            onClick = { window.reset() },
            enabled = window.zoomed,
            modifier = Modifier.heightIn(min = TOUCH_MIN_DP).semantics { contentDescription = "Show the whole round" },
        ) { Text("Reset", fontSize = 15.sp * textScale) }
    }
}

@Composable
private fun Legend(
    split: SeriesSplit,
    textScale: Float,
) {
    val items =
        if (split == SeriesSplit.DIRECTION) {
            listOf(SeriesKind.LEFT to "left circle", SeriesKind.RIGHT to "right circle")
        } else {
            listOf(SeriesKind.UP to "height (+ above target)", SeriesKind.OUT to "sideways (+ right, \u2212 left)")
        }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((kind, text) in items) {
            Box(Modifier.size(12.dp).background(colorOf(kind), CircleShape))
            Text(text, color = MUTED, fontSize = 12.sp * textScale)
        }
    }
}

@Composable
private fun ChartView(
    chart: Chart,
    window: TimeWindow,
    peakTimesSec: List<Double>,
    drops: List<Period>,
    withAxis: Boolean,
    textScale: Float,
    onReadout: (String?) -> Unit,
) {
    val measurer = rememberTextMeasurer()
    var size by remember { mutableStateOf(IntSize.Zero) }
    Column {
        Text(chart.label, color = Color.White, fontSize = 14.sp * textScale)
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(CHART_HEIGHT + if (withAxis) AXIS_HEIGHT else 0.dp)
                .clipToBounds()
                .semantics { contentDescription = "${chart.label} over the round" }
                .pointerInput(window) { zoomAndPan(window) { size } }
                .pointerInput(chart, window) {
                    detectTapGestures(
                        onDoubleTap = { window.reset() },
                        onTap = { tap -> onReadout(pickPoint(chart, window, size, tap, density, withAxis)?.title) },
                    )
                },
        ) {
            size = IntSize(this.size.width.toInt(), this.size.height.toInt())
            drawChart(chart, window, peakTimesSec, drops, withAxis, measurer, textScale)
        }
    }
}

private fun plotLeft(density: Float) = PLOT_PAD_LEFT.value * density

private fun plotWidth(
    width: Float,
    density: Float,
) = width - plotLeft(density) - PLOT_PAD_RIGHT.value * density

/** Two fingers zoom and move; one finger moves only once zoomed, so a swipe on the chart still turns the page. */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.zoomAndPan(
    window: TimeWindow,
    size: () -> IntSize,
) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        do {
            val event = awaitPointerEvent(PointerEventPass.Main)
            val fingers = event.changes.count { it.pressed }
            if (fingers >= 2 || (fingers == 1 && window.zoomed)) {
                val width = plotWidth(size().width.toFloat(), density)
                if (width > 0f) {
                    val zoom = event.calculateZoom()
                    val pan = event.calculatePan()
                    val centroid = event.calculateCentroid()
                    val anchor = ((centroid.x - plotLeft(density)) / width).toDouble().coerceIn(0.0, 1.0)
                    if (zoom != 1f) window.zoom(zoom.toDouble(), anchor)
                    if (pan.x != 0f) window.pan(-pan.x / width.toDouble())
                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                }
            }
        } while (event.changes.any { it.pressed })
    }
}

private fun androidx.compose.ui.input.pointer.PointerInputChange.positionChanged() = position != previousPosition

private fun pickPoint(
    chart: Chart,
    window: TimeWindow,
    size: IntSize,
    tap: Offset,
    density: Float,
    withAxis: Boolean,
): SeriesPoint? {
    val width = plotWidth(size.width.toFloat(), density)
    if (width <= 0f) return null
    val plot = plotArea(size, density, withAxis)
    var best: SeriesPoint? = null
    var bestAway = PICK_REACH_DP * density
    for (line in chart.series) {
        for (p in line.points) {
            val away = hypot(xOf(p.tSec, window, width, density) - tap.x, yOf(p.value, chart, plot) - tap.y)
            if (away <= bestAway) {
                bestAway = away
                best = p
            }
        }
    }
    return best
}

private class Plot(
    val top: Float,
    val bottom: Float,
)

private fun plotArea(
    size: IntSize,
    density: Float,
    withAxis: Boolean,
): Plot {
    val bottom = size.height - PLOT_PAD_BOTTOM.value * density - (if (withAxis) AXIS_HEIGHT.value * density else 0f)
    return Plot(PLOT_PAD_TOP.value * density, bottom)
}

private fun xOf(
    tSec: Double,
    window: TimeWindow,
    width: Float,
    density: Float,
): Float = plotLeft(density) + ((tSec - window.fromSec) / window.spanSec * width).toFloat()

private fun yOf(
    value: Double,
    chart: Chart,
    plot: Plot,
): Float {
    val v = value.coerceIn(chart.yMin, chart.yMax)
    return (plot.bottom - (v - chart.yMin) / (chart.yMax - chart.yMin) * (plot.bottom - plot.top)).toFloat()
}

private fun DrawScope.drawChart(
    chart: Chart,
    window: TimeWindow,
    peakTimesSec: List<Double>,
    drops: List<Period>,
    withAxis: Boolean,
    measurer: TextMeasurer,
    textScale: Float,
) {
    val d = density
    val width = plotWidth(size.width, d)
    val plot = plotArea(IntSize(size.width.toInt(), size.height.toInt()), d, withAxis)
    val left = plotLeft(d)
    val label = TextStyle(color = MUTED, fontSize = 11.sp * textScale, fontFamily = FontFamily.Monospace)

    fun x(t: Double) = xOf(t, window, width, d)

    clipRect(left, 0f, left + width, size.height) {
        // Drops are shaded, behind everything else
        for (p in drops) {
            val x1 = x(p.fromSec)
            drawRect(Color(0x21FF8A8A), Offset(x1, plot.top), Size(max(0f, x(p.toSec) - x1), plot.bottom - plot.top))
        }
        // Every peak of both circles, on every chart: their spacing shows the tempo
        for (t in peakTimesSec) drawLine(Color(0x1CFFFFFF), Offset(x(t), plot.top), Offset(x(t), plot.bottom), 1f)
        for (rule in chart.rules) {
            val at = yOf(rule.at, chart, plot)
            if (rule.kind == RuleKind.CENTER) {
                drawLine(Color(0x99FFFFFF), Offset(left, at), Offset(left + width, at), 1f)
            } else {
                drawLine(
                    Color(0x38FFFFFF),
                    Offset(left, at),
                    Offset(left + width, at),
                    1f,
                    pathEffect =
                        PathEffect.dashPathEffect(
                            floatArrayOf(
                                4 * d,
                                4 * d,
                            ),
                        ),
                )
            }
        }
        for (line in chart.series) drawSeries(line, chart, plot, window, width)
    }
    for (rule in chart.rules) {
        if (rule.label.isEmpty()) continue
        val result = measurer.measure(rule.label, label)
        drawText(result, topLeft = Offset(left - 6 * d - result.size.width, yOf(rule.at, chart, plot) - result.size.height / 2f))
    }
    if (withAxis) drawAxis(window, plot, left, width, measurer, label)
    if (chart.series.all { it.points.isEmpty() }) {
        val result = measurer.measure(chart.empty, label)
        drawText(result, topLeft = Offset(left + (width - result.size.width) / 2, (plot.top + plot.bottom - result.size.height) / 2))
    }
}

private fun DrawScope.drawSeries(
    line: SeriesLine,
    chart: Chart,
    plot: Plot,
    window: TimeWindow,
    width: Float,
) {
    val color = colorOf(line.kind)
    val d = density
    for (run in line.points.groupBy { it.run }.values) {
        for (i in 1 until run.size) {
            val a = run[i - 1]
            val b = run[i]
            drawLine(
                color,
                Offset(xOf(a.tSec, window, width, d), yOf(a.value, chart, plot)),
                Offset(xOf(b.tSec, window, width, d), yOf(b.value, chart, plot)),
                strokeWidth = 1.5f * d,
            )
        }
    }
    for (p in line.points) {
        val at = Offset(xOf(p.tSec, window, width, d), yOf(p.value, chart, plot))
        // A hollow mark is a value beyond the axis, drawn at its edge
        val beyond = p.value > chart.yMax || p.value < chart.yMin
        if (beyond) drawCircle(color, 3f * d, at, style = Stroke(1.5f * d)) else drawCircle(color, 2.5f * d, at)
    }
}

private fun DrawScope.drawAxis(
    window: TimeWindow,
    plot: Plot,
    left: Float,
    width: Float,
    measurer: TextMeasurer,
    style: TextStyle,
) {
    val d = density
    // Ticks for the part shown: round steps, at multiples of the step
    val ticks = timeTicks(window.spanSec.toDouble())
    val step = if (ticks.size > 1) ticks[1] - ticks[0] else 1.0
    var t = ceil(window.fromSec / step - FULL_EPS) * step
    while (t <= window.toSec + FULL_EPS) {
        val x = xOf(t, window, width, d)
        drawLine(MUTED, Offset(x, plot.bottom), Offset(x, plot.bottom + 4 * d), 1f)
        val result = measurer.measure(formatClock(t), style)
        val at = if (x > left + width - 30 * d) x - result.size.width else x - result.size.width / 2f
        drawText(result, topLeft = Offset(at, plot.bottom + 5 * d))
        t += step
    }
    drawLine(MUTED, Offset(left, plot.bottom), Offset(left + width, plot.bottom), 1f)
}
