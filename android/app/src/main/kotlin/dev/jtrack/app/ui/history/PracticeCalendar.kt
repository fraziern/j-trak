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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.jtrack.core.game.HistoryChartId
import dev.jtrack.core.game.PRACTICE_LEVELS
import dev.jtrack.core.game.PracticeDay
import dev.jtrack.core.game.calendarWeeks
import dev.jtrack.core.game.minutesText
import dev.jtrack.core.game.practiceLevel
import dev.jtrack.core.game.practiceSummary
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.WeekFields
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
private const val MAX_WEEKS = 26
private const val DAYS_PER_WEEK = 7

/** Month names are at least this many weeks apart, so they do not run into each other. */
private const val MONTH_LABEL_WEEKS = 3

/**
 * A square per day, a column per week, this week at the right: lighter for more minutes. A tap on a day says its
 * minutes and rounds. [days] holds every round of the shown app, whatever the filters.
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
        Modifier.fillMaxWidth().background(CARD, MaterialTheme.shapes.medium).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(HistoryChartId.PRACTICE.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp * textScale)
        Text(summary, color = Color.White, fontSize = 14.sp * textScale)
        CalendarGrid(days, today, picked, { picked = if (it == picked) null else it }, summary, textScale)
        picked?.let { Text(dayText(it, days[it]), color = Color.White, fontSize = 13.sp * textScale, fontFamily = FontFamily.Monospace) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PRACTICE_LEVELS.forEachIndexed { i, name ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(SWATCH).background(LEVEL_COLORS[i], RoundedCornerShape(CORNER)))
                    Text(name, color = MUTED, fontSize = 12.sp * textScale)
                }
            }
        }
        Text("Minutes in rounds each day. Counts every round, whatever the filters.", color = MUTED, fontSize = 12.sp * textScale)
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

/** The squares with the month names over them and the day names beside them; as many weeks as fit. */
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
        val firstDay = WeekFields.of(locale).firstDayOfWeek
        val dayNames =
            (0L until DAYS_PER_WEEK).map { measurer.measure(firstDay.plus(it).getDisplayName(DateTextStyle.SHORT, locale), style) }
        val density = LocalDensity.current
        val labelWidth = with(density) { dayNames.maxOf { it.size.width }.toDp() } + 6.dp
        val labelHeight = with(density) { dayNames.maxOf { it.size.height }.toDp() } + 4.dp
        val room = maxWidth - labelWidth
        val weekCount = (room / MIN_PITCH).toInt().coerceIn(1, MAX_WEEKS)
        val pitch = (room / weekCount).coerceAtMost(MAX_PITCH)
        val weeks = calendarWeeks(today, weekCount, firstDay)
        // The gesture outlives a recomposition, so it reads the callback of now.
        val tap by rememberUpdatedState(onTap)
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(labelHeight + pitch * DAYS_PER_WEEK)
                .semantics { contentDescription = "Practice calendar, the last $weekCount weeks. $summary" }
                .pointerInput(weeks, pitch, labelWidth, labelHeight) {
                    detectTapGestures { at ->
                        val x = at.x - labelWidth.toPx()
                        val y = at.y - labelHeight.toPx()
                        val inside = x >= 0 && y >= 0
                        tap(if (inside) weeks.getOrNull((x / pitch.toPx()).toInt())?.getOrNull((y / pitch.toPx()).toInt()) else null)
                    }
                },
        ) {
            val step = pitch.toPx()
            val side = step - CELL_GAP.toPx()
            val left = labelWidth.toPx()
            val top = labelHeight.toPx()
            // Every other day's name is enough to find a row.
            dayNames.forEachIndexed { i, name ->
                if (i % 2 == 1) drawText(name, topLeft = Offset(0f, top + i * step + (side - name.size.height) / 2))
            }
            // A month's name is over its first week; the first one is left out when the next is too close to it.
            val monthStarts = weeks.indices.filter { w -> w == 0 || weeks[w].first()?.month != weeks[w - 1].first()?.month }
            monthStarts.forEachIndexed { i, w ->
                val month = weeks[w].first()?.month ?: return@forEachIndexed
                val next = monthStarts.getOrNull(i + 1)
                if (next != null && next - w < MONTH_LABEL_WEEKS) return@forEachIndexed
                val name = measurer.measure(month.getDisplayName(DateTextStyle.SHORT, locale), style)
                if (left + w * step + name.size.width <= size.width) drawText(name, topLeft = Offset(left + w * step, 0f))
            }
            weeks.forEachIndexed { w, week ->
                week.forEachIndexed { d, date ->
                    if (date == null) return@forEachIndexed
                    val at = Offset(left + w * step, top + d * step)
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
