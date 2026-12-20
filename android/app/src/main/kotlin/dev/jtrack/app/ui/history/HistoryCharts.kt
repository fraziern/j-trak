package dev.jtrack.app.ui.history

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.jtrack.core.game.CHART_PAD_PX
import dev.jtrack.core.game.HistoryChart
import dev.jtrack.core.game.MAX_PATTERN_LENGTH
import dev.jtrack.core.game.MAX_SITESWAP_BALLS
import dev.jtrack.core.game.RoundEdit
import dev.jtrack.core.game.RoundRecord
import dev.jtrack.core.game.linePoints
import dev.jtrack.core.game.siteswapBalls
import dev.jtrack.core.util.jsToFixed
import kotlin.math.roundToInt

private val CARD = Color(0xFF1C1C24)
private val MUTED = Color(0xFFB8B8C4)
private val FIRST = Color(0xFF64B5F6)
private val SECOND = Color(0xFFFFB74D)
private val ZERO = Color(0x66FFFFFF)
private val MARK = Color(0x99FFFFFF)
private val CHART_HEIGHT = 80.dp
private val TOUCH_MIN = 48.dp
private const val DOT_RADIUS_DP = 3f

/**
 * One chart of the history: a value per round, oldest to newest, rounds spread evenly (a round's place is its order).
 * A tap picks the nearest round, marked in every chart and in the list; [picked] is that round's index.
 */
@Composable
fun LineChartCard(
    chart: HistoryChart,
    records: List<RoundRecord>,
    picked: Int?,
    onPick: (Int?) -> Unit,
    textScale: Float,
) {
    val spec = chart.spec
    Column(
        Modifier.fillMaxWidth().background(CARD, MaterialTheme.shapes.medium).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(spec.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp * textScale)
        val scale = chart.scale
        if (scale == null) {
            Text("No rounds with this yet.", color = MUTED, fontSize = 13.sp * textScale)
            return@Column
        }
        val description = "${spec.title}, oldest round to newest. ${spec.hint}"
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(CHART_HEIGHT)
                .semantics { contentDescription = description }
                .pointerInput(records.size) {
                    detectTapGestures { at ->
                        val pad = CHART_PAD_PX.toFloat()
                        val n = records.size
                        val inner = (size.width - 2 * pad).coerceAtLeast(1f)
                        val index = if (n <= 1) 0 else ((at.x - pad) / inner * (n - 1)).roundToInt().coerceIn(0, n - 1)
                        onPick(if (index == picked) null else index)
                    }
                },
        ) {
            val w = size.width.toDouble()
            val h = size.height.toDouble()
            val dot = DOT_RADIUS_DP * density
            if (chart.showsZeroLine) {
                val y = linePoints(listOf(0.0), scale, w, h, CHART_PAD_PX).first()?.second?.toFloat() ?: 0f
                drawLine(ZERO, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
            }
            if (picked != null) {
                val x = linePoints(List(records.size) { 0.0 }, scale, w, h, CHART_PAD_PX).getOrNull(picked)?.first?.toFloat()
                if (x != null) drawLine(MARK, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
            }
            for (line in chart.lines) {
                val color = if (line.second) SECOND else FIRST
                val points = linePoints(line.values, scale, w, h, CHART_PAD_PX)
                // A run of rounds with values is one line; a round without one breaks it.
                var path = Path()
                var count = 0

                fun flush() {
                    if (count > 1) drawPath(path, color, style = Stroke(width = 2f * density))
                    path = Path()
                    count = 0
                }
                for (p in points) {
                    if (p == null) {
                        flush()
                        continue
                    }
                    val at = Offset(p.first.toFloat(), p.second.toFloat())
                    if (count == 0) path.moveTo(at.x, at.y) else path.lineTo(at.x, at.y)
                    count++
                    drawCircle(color, dot, at)
                }
                flush()
            }
        }
        picked?.let { index ->
            val round = records.getOrNull(index)
            if (round != null) {
                val values =
                    chart.lines.joinToString(" · ") { l ->
                        "${l.label} ${l.values.getOrNull(index)?.let { jsToFixed(it, spec.digits) + spec.unit } ?: "–"}"
                    }
                Text("${roundDate(round)}: $values", color = Color.White, fontSize = 13.sp * textScale, fontFamily = FontFamily.Monospace)
            }
        }
        Text(
            chart.keys.joinToString(" · ") + "  (${chart.range})",
            color = MUTED,
            fontSize = 12.sp * textScale,
            fontFamily = FontFamily.Monospace,
        )
    }
}

/** The balls and pattern of a round, to change; Save keeps them, Cancel leaves the round as it was. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditRound(
    r: RoundRecord,
    patterns: List<String>,
    textScale: Float,
    onSave: (RoundEdit) -> Unit,
    onCancel: () -> Unit,
) {
    var balls by remember { mutableStateOf(r.balls) }
    var pattern by remember { mutableStateOf(r.pattern.orEmpty()) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Balls", color = MUTED, fontSize = 13.sp * textScale)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (n in listOf<Int?>(null) + (1..MAX_SITESWAP_BALLS)) {
                FilterChip(
                    selected = balls == n,
                    onClick = { balls = n },
                    colors = chipColors(),
                    label = { Text(n?.toString() ?: "–", fontSize = 15.sp * textScale) },
                    modifier = Modifier.heightIn(min = TOUCH_MIN),
                )
            }
        }
        OutlinedTextField(
            value = pattern,
            onValueChange = { text ->
                // A siteswap sets the ball count, once for each pattern typed: a count chosen after it stays.
                pattern = text.take(MAX_PATTERN_LENGTH)
                siteswapBalls(pattern)?.let { balls = it }
            },
            label = { Text("Pattern") },
            singleLine = true,
            colors =
                OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedLabelColor = MUTED,
                    unfocusedLabelColor = MUTED,
                    cursorColor = Color.White,
                ),
            modifier = Modifier.fillMaxWidth(),
        )
        if (patterns.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (p in patterns) {
                    TextButton(
                        onClick = {
                            pattern = p
                            siteswapBalls(p)?.let { balls = it }
                        },
                        modifier = Modifier.heightIn(min = TOUCH_MIN),
                    ) { Text(p, color = Color(0xFFD0BCFF)) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onSave(RoundEdit(balls, pattern)) }, modifier = Modifier.heightIn(min = TOUCH_MIN)) { Text("Save") }
            TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = TOUCH_MIN)) { Text("Cancel", color = Color(0xFFD0BCFF)) }
        }
    }
}
