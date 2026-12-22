package dev.jtrack.app.ui.history

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.jtrack.core.game.HistoryChartId
import dev.jtrack.core.game.PRACTICE_LEVELS
import dev.jtrack.core.game.PracticeDay
import dev.jtrack.core.game.calendarColumns
import dev.jtrack.core.game.minutesText
import dev.jtrack.core.game.practiceLevel
import dev.jtrack.core.game.practiceSummary
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import java.time.format.TextStyle as DateTextStyle

private val CARD = Color(0xFF1C1C24)
private val MUTED = Color(0xFFB8B8C4)

// One blue, lighter with more practice; a day without any is a gray just off the card.
private val LEVEL_COLORS =
    listOf(Color(0xFF2E2E38), Color(0xFF1757AC), Color(0xFF257DE0), Color(0xFF6AABF1), Color(0xFFB6D5F8))
private val MIN_PITCH = 22.dp
private val MAX_PITCH = 30.dp
private val CELL_GAP = 3.dp
private val SWATCH = 12.dp
private val CORNER = 3.dp
private val LABEL_GAP = 6.dp

/** Days per column: runs of days, not weeks, so the card stays short. */
private const val ROWS = 3
private const val MAX_COLUMNS = 30

/**
 * A square per day in columns of three, today last: lighter for more minutes. A tap on a day says its minutes and
 * rounds in place of the summary. [days] holds every round of the shown app, whatever the filters.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PracticeCalendar(
    days: Map<LocalDate, PracticeDay>,
    today: LocalDate,
    textScale: Float,
) {
    var picked by remember(days) { mutableStateOf<LocalDate?>(null) }
    val summary = practiceSummary(days, today)
    Column(
        Modifier.fillMaxWidth().background(CARD, MaterialTheme.shapes.medium).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) {
            Text(HistoryChartId.PRACTICE.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp * textScale)
            val said = picked?.let { dayText(it, days[it]) } ?: summary
            Text(said, color = Color.White, fontSize = 14.sp * textScale)
        }
        CalendarGrid(days, today, picked, { picked = if (it == picked) null else it }, summary, textScale)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            PRACTICE_LEVELS.forEachIndexed { i, name ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(SWATCH).background(LEVEL_COLORS[i], RoundedCornerShape(CORNER)))
                    Text(name, color = MUTED, fontSize = 12.sp * textScale)
                }
            }
            Text("· every round, any filter", color = MUTED, fontSize = 12.sp * textScale)
        }
    }
}

private fun dayText(
    date: LocalDate,
    day: PracticeDay?,
): String {
    val what =
        if (day == null) "no practice" else "${minutesText(day.minutes)}, ${day.rounds} ${if (day.rounds == 1) "round" else "rounds"}"
    return "${DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(date)}: $what"
}

/** The squares with month names over the columns where a month starts; as many columns as fit. */
@Composable
private fun CalendarGrid(
    days: Map<LocalDate, PracticeDay>,
    today: LocalDate,
    picked: LocalDate?,
    onTap: (LocalDate?) -> Unit,
    summary: String,
    textScale: Float,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val locale = Locale.getDefault()
        val measurer = rememberTextMeasurer()
        val style = TextStyle(color = MUTED, fontSize = 11.sp * textScale)
        val density = LocalDensity.current
        val labelHeight =
            with(density) {
                measurer
                    .measure("Sep", style)
                    .size.height
                    .toDp()
            } + 2.dp
        val columnCount = (maxWidth / MIN_PITCH).toInt().coerceIn(1, MAX_COLUMNS)
        val pitch = (maxWidth / columnCount).coerceAtMost(MAX_PITCH)
        val columns = calendarColumns(today, columnCount, ROWS)
        // The gesture outlives a recomposition, so it reads the callback of now.
        val tap by rememberUpdatedState(onTap)
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(labelHeight + pitch * ROWS)
                .semantics { contentDescription = "Practice calendar, the last ${columnCount * ROWS} days. $summary" }
                .pointerInput(columns, pitch, labelHeight) {
                    detectTapGestures { at ->
                        val y = at.y - labelHeight.toPx()
                        val column = columns.getOrNull((at.x / pitch.toPx()).toInt())
                        tap(if (y >= 0) column?.getOrNull((y / pitch.toPx()).toInt()) else null)
                    }
                },
        ) {
            val step = pitch.toPx()
            val side = step - CELL_GAP.toPx()
            val top = labelHeight.toPx()
            // A month's name is over the column with its 1st (the first column's month too). From the right, so the
            // newest months win when two would run into each other.
            val labels =
                columns.indices.mapNotNull { c ->
                    val first = columns[c].firstOrNull { it.dayOfMonth == 1 } ?: columns[c].first().takeIf { c == 0 }
                    first?.let { c to it.month }
                }
            var roomEnd = size.width
            labels.asReversed().forEach { (c, month) ->
                val name = measurer.measure(month.getDisplayName(DateTextStyle.SHORT, locale), style)
                val x = c * step
                if (x + name.size.width <= roomEnd) {
                    drawText(name, topLeft = Offset(x, 0f))
                    roomEnd = x - LABEL_GAP.toPx()
                }
            }
            columns.forEachIndexed { c, column ->
                column.forEachIndexed { r, date ->
                    val at = Offset(c * step, top + r * step)
                    val corner = CornerRadius(CORNER.toPx())
                    drawRoundRect(LEVEL_COLORS[practiceLevel(days[date])], at, Size(side, side), corner)
                    if (date == picked) {
                        drawRoundRect(Color.White, at, Size(side, side), corner, style = Stroke(2.dp.toPx()))
                    } else if (date == today) {
                        drawRoundRect(MUTED, at, Size(side, side), corner, style = Stroke(1.dp.toPx()))
                    }
                }
            }
        }
    }
}
