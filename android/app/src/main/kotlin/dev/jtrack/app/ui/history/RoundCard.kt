package dev.jtrack.app.ui.history

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.jtrack.app.ui.dashboard.ArcLeftColor
import dev.jtrack.app.ui.dashboard.ArcRightColor
import dev.jtrack.core.game.RoundEdit
import dev.jtrack.core.game.RoundRecord
import dev.jtrack.core.game.Side
import dev.jtrack.core.game.THUMB_CENTER_Y
import dev.jtrack.core.game.THUMB_HEIGHT
import dev.jtrack.core.game.THUMB_LEFT_X
import dev.jtrack.core.game.THUMB_RIGHT_X
import dev.jtrack.core.game.THUMB_TARGET_RADIUS
import dev.jtrack.core.game.THUMB_WIDTH
import dev.jtrack.core.game.ThumbDot
import dev.jtrack.core.game.roundCardText
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The test tag of the part of a round's card that opens its dashboard. */
const val ROUND_CARD = "round-card"

/** What a card's plot says to TalkBack. */
const val THUMB_DESCRIPTION = "Plot of where the peaks landed"

private val CARD = Color(0xFF1C1C24)
private val MUTED = Color(0xFFB8B8C4)
private val HIGHLIGHT = Color(0xFF2C2C3C)
private val PLOT = Color(0xFF14141A)
private val TARGET = Color(0x99FFFFFF)
private val BEST = Color(0xFFE6B422)
private val ON_BEST = Color(0xFF1B1400)
private const val DOT_RADIUS_DP = 1.6f
private const val DOT_ALPHA = 0.85f

/** When a card says a round ended: short, as "Dec 20, 2:32 PM" in the phone's language. */
private val cardDateFormat: DateTimeFormatter =
    DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(Locale.getDefault(), "MMMdjmm"))

/**
 * One round: a plot of its peaks ([thumb], null when switched off), its score, what was juggled, and when. A tap opens
 * its dashboard; the menu edits its balls and pattern or deletes it. The other numbers are on its dashboard.
 */
@Composable
internal fun RoundCard(
    r: RoundRecord,
    textScale: Float,
    highlighted: Boolean,
    best: Boolean,
    thumb: (@Composable () -> Unit)?,
    canOpen: Boolean,
    editing: Boolean,
    patterns: List<String>,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onCancelEdit: () -> Unit,
    onSave: (RoundEdit) -> Unit,
    onDelete: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(if (highlighted) HIGHLIGHT else CARD),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .weight(1f)
                    .testTag(ROUND_CARD)
                    .clickable(enabled = canOpen, onClickLabel = "Open", onClick = onOpen)
                    .padding(start = if (thumb == null) 14.dp else 8.dp, top = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                thumb?.invoke()
                CardText(r, best, textScale, Modifier.weight(1f))
            }
            CardMenu(onEdit, onDelete)
        }
        if (editing) {
            Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp)) {
                EditRound(r, patterns, textScale, onSave, onCancelEdit)
            }
        }
    }
}

/** The score, what was juggled, and when. Lines wrap, so large text is never cut off. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardText(
    r: RoundRecord,
    best: Boolean,
    textScale: Float,
    modifier: Modifier,
) {
    val text = roundCardText(r)
    val ended = cardDateFormat.format(Instant.ofEpochMilli(r.endedAtMs).atZone(ZoneId.systemDefault()))
    Column(modifier) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            val score = r.score
            if (score != null) BigNumber("${score.score}", "score", textScale) else BigNumber("%,d".format(r.points), "pts", textScale)
            text.hit?.let { BigNumber(it, "hit", textScale) }
            BigNumber("%,d".format(text.throws), if (text.throws == 1) "throw" else "throws", textScale)
            if (best) {
                Text(
                    "★ Best",
                    color = ON_BEST,
                    fontSize = 12.sp * textScale,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.background(BEST, RoundedCornerShape(9.dp)).padding(horizontal = 7.dp),
                )
            }
        }
        Text(text.what, color = Color.White, fontSize = 14.sp * textScale)
        Text(listOfNotNull(ended, text.tempo).joinToString(" · "), color = MUTED, fontSize = 13.sp * textScale)
    }
}

@Composable
private fun BigNumber(
    value: String,
    unit: String,
    textScale: Float,
) {
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(fontSize = 17.sp * textScale, fontWeight = FontWeight.Bold)) { append(value) }
            withStyle(SpanStyle(fontSize = 12.sp * textScale, color = MUTED)) { append(" $unit") }
        },
        color = Color.White,
    )
}

@Composable
private fun CardMenu(
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = "Edit or delete", tint = MUTED)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Edit") },
                onClick = {
                    open = false
                    onEdit()
                },
            )
            DropdownMenuItem(
                text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                onClick = {
                    open = false
                    onDelete()
                },
            )
        }
    }
}

/**
 * The round's peaks around its two targets, in the dashboard's side colors. [dots] is null while they are read (the
 * targets alone are drawn), or when the round's peaks are [missing], which it says.
 */
@Composable
internal fun PeakThumb(
    dots: List<ThumbDot>?,
    missing: Boolean,
) {
    val box = Modifier.size(THUMB_WIDTH.dp, THUMB_HEIGHT.dp).clip(RoundedCornerShape(8.dp)).background(PLOT)
    if (missing) {
        Box(box, contentAlignment = Alignment.Center) { Text("No plot", color = MUTED, fontSize = 12.sp) }
        return
    }
    Canvas(box.semantics { contentDescription = THUMB_DESCRIPTION }) {
        val dp = density // the plot is laid out in dp
        for (x in listOf(THUMB_LEFT_X, THUMB_RIGHT_X)) {
            val center = Offset(x.toFloat() * dp, THUMB_CENTER_Y.toFloat() * dp)
            drawCircle(TARGET, THUMB_TARGET_RADIUS.toFloat() * dp, center, style = Stroke(dp))
        }
        for (dot in dots.orEmpty()) {
            val color = if (dot.side == Side.LEFT) ArcLeftColor else ArcRightColor
            drawCircle(color, DOT_RADIUS_DP * dp, Offset(dot.x.toFloat() * dp, dot.y.toFloat() * dp), alpha = DOT_ALPHA)
        }
    }
}
