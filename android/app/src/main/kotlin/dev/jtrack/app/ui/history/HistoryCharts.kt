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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.jtrack.core.game.CHART_PAD_PX
import dev.jtrack.core.game.MAX_PATTERN_LENGTH
import dev.jtrack.core.game.MAX_SITESWAP_BALLS
import dev.jtrack.core.game.RoundEdit
import dev.jtrack.core.game.RoundRecord
import dev.jtrack.core.game.TrendChart
import dev.jtrack.core.game.linePoints
import dev.jtrack.core.game.siteswapBalls
import kotlin.math.roundToInt

private val CARD = Color(0xFF1C1C24)
private val MUTED = Color(0xFFB8B8C4)
private val TREND = Color(0xFF64B5F6)
private val ROUND = Color(0x8064B5F6)
private val MARK = Color(0x99FFFFFF)
private val CHART_HEIGHT = 80.dp
private val TOUCH_MIN = 48.dp
private const val DOT_RADIUS_DP = 3f
private const val TREND_WIDTH_DP = 2.5f

/**
 * One chart of the history: a faint dot per round, oldest to newest, rounds spread evenly (a round's place is its
 * order), and a bold line for the average of the last rounds up to each. A tap picks the nearest round, marked in every
 * chart and in the list; [picked] is that round's index.
 */
@Composable
fun TrendChartCard(
    chart: TrendChart,
    records: List<RoundRecord>,
    picked: Int?,
    onPick: (Int?) -> Unit,
    textScale: Float,
) {
    Column(
        Modifier.fillMaxWidth().background(CARD, MaterialTheme.shapes.medium).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(chart.id.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp * textScale)
        val scale = chart.scale
        if (scale == null) {
            Text("No rounds with this yet.", color = MUTED, fontSize = 13.sp * textScale)
            return@Column
        }
        Text(chart.hint, color = MUTED, fontSize = 12.sp * textScale)
        val description = "${chart.id.title}, oldest round to newest, ${chart.legend}. ${chart.hint}"
        // The gesture outlives a recomposition, so it reads the pick and the callback of now.
        val pickedNow by rememberUpdatedState(picked)
        val pick by rememberUpdatedState(onPick)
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
                        pick(if (index == pickedNow) null else index)
                    }
                },
        ) {
            val w = size.width.toDouble()
            val h = size.height.toDouble()
            if (picked != null) {
                val x = linePoints(List(records.size) { 0.0 }, scale, w, h, CHART_PAD_PX).getOrNull(picked)?.first?.toFloat()
                if (x != null) drawLine(MARK, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
            }
            for (p in linePoints(chart.values, scale, w, h, CHART_PAD_PX)) {
                if (p != null) drawCircle(ROUND, DOT_RADIUS_DP * density, Offset(p.first.toFloat(), p.second.toFloat()))
            }
            // The average is over the rounds that have a value, so the line passes over those that have none.
            val line = Path()
            linePoints(chart.trend, scale, w, h, CHART_PAD_PX).filterNotNull().forEachIndexed { i, p ->
                if (i == 0) line.moveTo(p.first.toFloat(), p.second.toFloat()) else line.lineTo(p.first.toFloat(), p.second.toFloat())
            }
            drawPath(line, TREND, style = Stroke(width = TREND_WIDTH_DP * density, join = StrokeJoin.Round))
        }
        picked?.let { index ->
            val round = records.getOrNull(index)
            if (round != null) {
                val values = "${chart.text(chart.values.getOrNull(index))} · average ${chart.text(chart.trend.getOrNull(index))}"
                Text("${roundDate(round)}: $values", color = Color.White, fontSize = 13.sp * textScale, fontFamily = FontFamily.Monospace)
            }
        }
        Text("● each round  ━ ${chart.legend}", color = MUTED, fontSize = 12.sp * textScale, fontFamily = FontFamily.Monospace)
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
