package dev.jtrack.app.ui.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.jtrack.app.pipeline.ShownRound
import dev.jtrack.core.game.BlockPart
import dev.jtrack.core.game.MetricsBlock
import dev.jtrack.core.game.MetricsInput
import dev.jtrack.core.game.RoundDetail
import dev.jtrack.core.game.RoundSteadiness
import dev.jtrack.core.game.dotSchedule
import dev.jtrack.core.game.formatClock
import dev.jtrack.core.game.juggledText
import dev.jtrack.core.game.metricsBlocks
import dev.jtrack.core.game.nonstopClock
import dev.jtrack.core.game.streakLabel
import dev.jtrack.core.game.talliedPoints
import dev.jtrack.core.game.timeColor
import kotlinx.coroutines.launch

private val TOUCH_MIN_DP = 48.dp
private val PANEL = Color(0xF0101014)
private val MUTED = Color(0xFFB8B8C4)

/** From this width (times the text size) the details of a dot fit beside the Peaks and Trails switch. */
private val WIDE_CARD_DP = 700.dp

/** The least height of the picture. */
private val MIN_PICTURE_DP = 120.dp
private const val PAGES = 3

/** A pattern name with more characters than this is a long one. */
private const val LONG_NAME = 8
private val JUGGLED_MAX_DP = 160.dp
private const val LEGEND_STOPS = 5
private const val MIN_TEXT = 0.9f
private const val POINTS_SP = 38

/** The points are large already: they grow only this much with the text size, so the tabs stay beside them. */
private const val POINTS_MAX_SCALE = 1.3f

/**
 * The round dashboard (Android SPEC N7): swipeable cards, one for the peaks or trails on the still, one for the
 * numbers, one for the time series. The pattern, or the ball count, heads it. [onClose] closes it. [title] is "Round over" after a round, or the date of a past
 * round opened from the history.
 */
@Composable
fun RoundDashboard(
    shown: ShownRound,
    interruption: String?,
    textScale: Float,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "Round over",
) {
    val detail = shown.round.detail
    val pager = rememberPagerState { PAGES }
    val scope = rememberCoroutineScope()
    val record = shown.round.record
    // How far the dots have come in, for the points that count up with them. It never goes back: when the dots come in
    // again (from another tab, or from Trails), the points stay.
    var dotsMs by remember(shown.round) { mutableDoubleStateOf(if (detail == null) Double.POSITIVE_INFINITY else 0.0) }
    Column(modifier.background(PANEL).padding(horizontal = 16.dp, vertical = 8.dp)) {
        // The tabs go under the title in a narrow window (split screen).
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(24.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Column {
                    val juggled = juggledText(record)
                    if (juggled != null) Juggled(juggled, textScale)
                    val hits = "${record.hits}/${record.throws} hits"
                    if (juggled == null) {
                        Text(title, color = Color.White, fontSize = 22.sp * textScale, fontWeight = FontWeight.Bold)
                        Text(hits, color = MUTED, fontSize = 14.sp * textScale)
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(title, color = MUTED, fontSize = 14.sp * textScale)
                            Text(hits, color = MUTED, fontSize = 14.sp * textScale)
                        }
                    }
                    interruption?.let { Text("Ended early: $it", color = Color.Yellow, fontSize = 14.sp * textScale) }
                }
                PointsAndStreak(textScale, record.steadiness) { Points(record.points, detail, { dotsMs }, textScale) }
            }
            FlowRow(itemVerticalAlignment = Alignment.CenterVertically) {
                for ((i, label) in listOf("Picture", "Numbers", "Charts").withIndex()) {
                    TextButton(
                        onClick = { scope.launch { pager.animateScrollToPage(i) } },
                        modifier = Modifier.heightIn(min = TOUCH_MIN_DP),
                    ) {
                        Text(
                            label,
                            color = if (pager.currentPage == i) Color.White else MUTED,
                            fontWeight = if (pager.currentPage == i) FontWeight.Bold else FontWeight.Normal,
                            fontSize = 16.sp * textScale,
                        )
                    }
                }
                Button(onClick = onClose, modifier = Modifier.heightIn(min = TOUCH_MIN_DP)) { Text("Done") }
            }
        }
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { page ->
            if (detail == null) {
                Text("This round has no detail to show.", color = MUTED, modifier = Modifier.padding(16.dp))
            } else if (page == 0) {
                PeaksCard(detail, textScale) { dotsMs = maxOf(dotsMs, it) }
            } else if (page == 1) {
                NumbersCard(shown, detail, textScale)
            } else {
                ChartsCard(detail, textScale)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.Center) {
            repeat(PAGES) { i ->
                val on = pager.currentPage == i
                Box(Modifier.padding(4.dp).size(8.dp).background(if (on) Color.White else Color(0x66FFFFFF), CircleShape))
            }
        }
    }
}

/** What was juggled, in large text; a long pattern name is smaller, on up to two lines. */
@Composable
private fun Juggled(
    text: String,
    textScale: Float,
) {
    val long = text.length > LONG_NAME
    Text(
        text,
        color = Color.White,
        fontSize = (if (long) 18 else 30).sp * minOf(textScale, POINTS_MAX_SCALE),
        fontWeight = FontWeight.Bold,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = JUGGLED_MAX_DP * minOf(textScale, POINTS_MAX_SCALE)),
    )
}

/** The [points] with the longest nonstop time beside them, or under them, smaller, with text too large for that. */
@Composable
private fun PointsAndStreak(
    textScale: Float,
    steadiness: RoundSteadiness?,
    points: @Composable () -> Unit,
) {
    if (steadiness == null) {
        points()
    } else if (textScale < POINTS_MAX_SCALE) {
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            points()
            Text(bigNumber(nonstopClock(steadiness), streakLabel(steadiness), textScale), color = Color.White)
        }
    } else {
        Column {
            points()
            val text = "${nonstopClock(steadiness)} ${streakLabel(steadiness)}"
            Text(text, color = Color.White, fontSize = 18.sp * POINTS_MAX_SCALE)
        }
    }
}

private fun bigNumber(
    value: String,
    unit: String,
    scale: Float,
) = buildAnnotatedString {
    withStyle(SpanStyle(fontSize = POINTS_SP.sp * scale, fontWeight = FontWeight.Bold)) { append(value) }
    withStyle(SpanStyle(fontSize = 18.sp * scale)) { append(" $unit") }
}

/** The round's [total] points in large text, counting up from 0 as the dots come in ([dotsMs]). */
@Composable
private fun Points(
    total: Int,
    detail: RoundDetail?,
    dotsMs: () -> Double,
    textScale: Float,
) {
    val throws = remember(detail) { detail?.throws.orEmpty().sortedBy { it.tSec } }
    val schedule = remember(throws) { dotSchedule(throws) }

    fun line(points: Int) = bigNumber("$points", "points", minOf(textScale, POINTS_MAX_SCALE))
    Box {
        // The final text holds its room, so the tabs beside it do not move as the number gets longer.
        Text(line(total), Modifier.alpha(0f).clearAndSetSemantics {})
        Text(line(talliedPoints(throws, schedule, dotsMs(), total)), color = Color.White)
    }
}

@Composable
private fun PeaksCard(
    detail: RoundDetail,
    textScale: Float,
    onDotsMs: (Double) -> Unit,
) {
    var view by remember { mutableStateOf(ScatterView.PEAKS) }
    var picked by remember { mutableStateOf<Picked?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // The details go beside the switch where there is room, to leave the height to the picture.
        val wide = maxWidth >= WIDE_CARD_DP * textScale
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                for ((v, label) in listOf(ScatterView.PEAKS to "Peaks", ScatterView.TRAILS to "Trails")) {
                    FilterChip(
                        selected = view == v,
                        onClick = {
                            view = v
                            picked = null
                        },
                        enabled = v == ScatterView.PEAKS || detail.arcs.isNotEmpty(),
                        label = { Text(label, fontSize = 15.sp * textScale) },
                        modifier = Modifier.heightIn(min = TOUCH_MIN_DP),
                    )
                }
                Legend(detail, view, textScale)
                if (wide) PickedLine(picked, view, detail.mirrored, textScale, Modifier.weight(1f), TextAlign.End)
            }
            val empty = if (view == ScatterView.PEAKS) detail.throws.isEmpty() else detail.arcs.isEmpty()
            if (empty) {
                Text(if (view == ScatterView.PEAKS) "No scored throws this round." else "No trails this round.", color = MUTED)
            }
            BoxWithConstraints(Modifier.weight(1f, fill = false).fillMaxWidth()) {
                // It scrolls only in a window too low for a picture worth looking at.
                val space = DpSize(maxWidth, maxOf(maxHeight, MIN_PICTURE_DP))
                Box(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
                    PeaksPlot(
                        detail,
                        view,
                        picked,
                        { picked = it },
                        space,
                        Modifier.semantics {
                            contentDescription =
                                if (view == ScatterView.PEAKS) {
                                    "Throw peaks on the picture, lighter early in the round and darker later"
                                } else {
                                    "The path of every counted throw on the picture, one color for each direction it travels"
                                }
                        },
                        onDotsMs,
                    )
                }
            }
            if (!wide) PickedLine(picked, view, detail.mirrored, textScale)
        }
    }
}

/** The details of the [picked] dot or path, or how to get them. */
@Composable
private fun PickedLine(
    picked: Picked?,
    view: ScatterView,
    mirrored: Boolean,
    textScale: Float,
    modifier: Modifier = Modifier,
    align: TextAlign = TextAlign.Start,
) {
    Text(
        picked?.let { pickedText(it, mirrored) } ?: "Tap a ${if (view == ScatterView.PEAKS) "dot" else "path"} for its details",
        color = if (picked == null) MUTED else Color.White,
        fontSize = 14.sp * textScale,
        textAlign = align,
        modifier = modifier,
    )
}

/** The time ramp for the peaks, the two direction colors for the trails. */
@Composable
private fun Legend(
    detail: RoundDetail,
    view: ScatterView,
    textScale: Float,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (view == ScatterView.PEAKS) {
            val ramp = (0 until LEGEND_STOPS).map { timeColor(it / (LEGEND_STOPS - 1.0)).toColor() }
            Text("start 0:00", color = MUTED, fontSize = 12.sp * textScale)
            Box(Modifier.width(96.dp).heightIn(min = 10.dp).background(Brush.horizontalGradient(ramp)))
            Text("${formatClock(kotlin.math.round(detail.endSec))} end", color = MUTED, fontSize = 12.sp * textScale)
        } else {
            Box(Modifier.size(14.dp).background(ArcRightColor, CircleShape))
            Text("left to right", color = MUTED, fontSize = 12.sp * textScale)
            Box(Modifier.size(14.dp).background(ArcLeftColor, CircleShape))
            Text("right to left", color = MUTED, fontSize = 12.sp * textScale)
        }
    }
}

@Composable
private fun ChartsCard(
    detail: RoundDetail,
    textScale: Float,
) {
    SeriesCharts(detail, textScale, Modifier.fillMaxSize().verticalScroll(rememberScrollState()))
}

@Composable
private fun NumbersCard(
    shown: ShownRound,
    detail: RoundDetail,
    textScale: Float,
) {
    val record = shown.round.record
    val blocks =
        remember(shown) {
            metricsBlocks(
                MetricsInput(
                    throws = detail.throws,
                    endSec = detail.endSec,
                    durationSec = record.durationSec,
                    plannedSec = record.plannedSec,
                    summary = detail.summary,
                    mode = detail.mode,
                    mirrored = detail.mirrored,
                    earlier = shown.earlier,
                    metronomeBpm = detail.metronomeBpm,
                    steadiness = record.steadiness,
                ),
            )
        }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        blocks.forEach { Block(it, textScale) }
        Spacer(Modifier.size(8.dp))
    }
}

@Composable
private fun Block(
    block: MetricsBlock,
    textScale: Float,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(block.title, color = Color.White, fontSize = 17.sp * textScale, fontWeight = FontWeight.Bold)
        for (part in block.parts) {
            when (part) {
                is BlockPart.Stats ->
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        part.items.forEach { Text(it, color = Color.White, fontSize = 22.sp * textScale, fontWeight = FontWeight.Bold) }
                    }
                is BlockPart.Line ->
                    Text(part.text, color = MUTED, fontSize = (if (part.note) 12 else 14).sp * textScale)
                is BlockPart.Table -> Table(part, textScale)
            }
        }
    }
}

@Composable
private fun Table(
    table: BlockPart.Table,
    textScale: Float,
) {
    val size = 14.sp * maxOf(textScale, MIN_TEXT)
    val labelWidth: Dp = 120.dp
    Column {
        if (table.head.any { it.isNotEmpty() }) {
            Row {
                table.head.forEachIndexed { i, cell -> Cell(cell, i, size, labelWidth, MUTED) }
            }
        }
        table.rows.forEach { row ->
            Row {
                row.forEachIndexed { i, cell -> Cell(cell, i, size, labelWidth, if (i == 0) MUTED else Color.White) }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Cell(
    text: String,
    column: Int,
    size: androidx.compose.ui.unit.TextUnit,
    labelWidth: Dp,
    color: Color,
) {
    Text(
        text,
        color = color,
        fontSize = size,
        fontFamily = FontFamily.Monospace,
        textAlign = if (column == 0) TextAlign.Start else TextAlign.End,
        modifier = (if (column == 0) Modifier.width(labelWidth) else Modifier.weight(1f)).padding(vertical = 2.dp, horizontal = 4.dp),
    )
}
