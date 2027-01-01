package dev.jtrack.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.jtrack.app.pipeline.ControlsView
import dev.jtrack.app.pipeline.EditMode
import dev.jtrack.app.pipeline.LiveGame
import dev.jtrack.core.game.ArcadeKind
import dev.jtrack.core.game.ArcadePopup
import dev.jtrack.core.game.BALL_COUNTS
import dev.jtrack.core.game.RoundMode
import dev.jtrack.core.game.RoundPhase
import dev.jtrack.core.game.drillLabel
import dev.jtrack.core.game.formatClock

/**
 * The whole app's look: white on black, as in a camera app. White marks what is selected; only Start has a color. Every
 * screen is dark, so without it Material's light theme draws dark text on them.
 */
@Composable
internal fun JTrakTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = CONTROL_COLORS, content = content)

/** White text for an outlined button: Material's gray looks switched off next to white text. */
@Composable
internal fun actionColors() = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)

private val DIM = Color(0xFFA3A3A3)
private val SOFT = Color(0xFFC4C4C4)
private val CONTROL_COLORS =
    darkColorScheme(
        primary = Color.White,
        onPrimary = Color.Black,
        secondaryContainer = Color.White, // a selected chip
        onSecondaryContainer = Color.Black,
        surface = Color.Black,
        onSurface = Color.White,
        onSurfaceVariant = SOFT,
        surfaceContainerHigh = Color(0xFF1B1C1E), // a dialog
        surfaceContainerHighest = Color(0xFF2A2C2F), // a switch that is off
        outline = Color(0xFF8A8A8A),
        outlineVariant = Color(0xFF8A8A8A),
    )

/** The targets' color, so Start is the one thing in color among the controls. */
private val START_COLOR = Color(0xFF00E0A0)

/** On the cover screen; at least 72 dp high, for a thumb that comes from the phone's edge. */
private val START_SIZE = DpSize(86.dp, 72.dp)
private val START_SIZE_LARGE = DpSize(148.dp, 88.dp)

/** The corners of a control and of Start, for the tutorial's line around them too. */
internal val CONTROL_CORNER = 14.dp
internal val START_CORNER = 20.dp
private val ICON_CONTROL = DpSize(66.dp, 60.dp)
private val TARGET_CONTROL = DpSize(86.dp, 76.dp)
private val MODE_SIZE = DpSize(70.dp, 50.dp)
private val BAR_PADDING = 12.dp

/** The narrowest window with a bar on each side of the picture; a narrower one (split screen) has them all below it. */
internal val SIDE_BARS_MIN_WIDTH = 640.dp

/** The least height the controls below the picture need. */
internal val PANEL_MIN_HEIGHT = 192.dp

/** Below this width the panel's buttons are one row that scrolls sideways, Start first: the four setup buttons need it beside Start. */
private val WIDE_PANEL_MIN = 780.dp

/** Left of the picture: settings, round history, ball count and round length. Empty but as wide during a round, so the picture stays put. */
@Composable
internal fun SetupBar(
    game: LiveGame,
    g: ControlsView,
    openMenu: () -> Unit,
    openHistory: () -> Unit,
) {
    Bar(Modifier.width(ICON_CONTROL.width)) {
        if (g.round.phase == RoundPhase.IDLE) SetupControls(game, g, openMenu, openHistory)
    }
}

/** Right of the picture: the modes, and Start between Edit targets and Suggest targets. During a round only Stop, in Start's place. */
@Composable
internal fun PlayBar(
    game: LiveGame,
    g: ControlsView,
    onPlaced: (WizardStep, Rect) -> Unit,
) {
    val idle = g.round.phase == RoundPhase.IDLE
    Row(Modifier.width(MODE_SIZE.width + TARGET_CONTROL.width + GAP), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(MODE_SIZE.width)) {
            if (idle) {
                Column(
                    Modifier.selectableGroup().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(GAP),
                ) { ModeButtons(game, g) }
            }
        }
        BoxWithConstraints(Modifier.width(TARGET_CONTROL.width)) {
            // A window too short for all three (split screen) scrolls, with Start on top.
            val startFirst = maxHeight < START_SIZE.height + TARGET_CONTROL.height * 2 + BAR_PADDING * 2
            Bar(Modifier.fillMaxWidth(), centered = !idle) {
                if (startFirst) StartOrStop(game, g, START_SIZE, onPlaced)
                if (idle) EditControl(game, g, onPlaced)
                if (!startFirst) StartOrStop(game, g, START_SIZE, onPlaced)
                if (idle) SuggestControl(game, onPlaced)
            }
        }
    }
}

/** Under the picture (the inner screen, tabletop, a narrow window): all the controls, or in a round its clock and score. */
@Composable
internal fun ControlPanel(
    game: LiveGame,
    g: ControlsView,
    openMenu: () -> Unit,
    openHistory: () -> Unit,
    textScale: Float,
    onPlaced: (WizardStep, Rect) -> Unit,
    modifier: Modifier,
) {
    BoxWithConstraints(modifier.systemGestureExclusion(), contentAlignment = Alignment.Center) {
        val wide = maxWidth >= WIDE_PANEL_MIN
        when {
            g.round.phase != RoundPhase.IDLE -> RoundPanel(game, g, textScale, onPlaced, if (wide) 24.dp else GAP, maxHeight)
            else ->
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(vertical = GAP),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (wide) 20.dp else GAP),
                ) {
                    Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(GAP)) { ModeButtons(game, g) }
                    if (wide) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(1f), Arrangement.spacedBy(GAP)) { SetupControls(game, g, openMenu, openHistory) }
                            StartOrStop(game, g, START_SIZE_LARGE, onPlaced)
                            Row(Modifier.weight(1f), Arrangement.spacedBy(GAP, Alignment.End)) {
                                EditControl(game, g, onPlaced)
                                SuggestControl(game, onPlaced)
                            }
                        }
                    } else {
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = GAP),
                            Arrangement.spacedBy(GAP),
                            Alignment.CenterVertically,
                        ) {
                            StartOrStop(game, g, START_SIZE, onPlaced)
                            EditControl(game, g, onPlaced)
                            SuggestControl(game, onPlaced)
                            SetupControls(game, g, openMenu, openHistory)
                        }
                    }
                }
        }
    }
}

/** The round's numbers, big enough to read while juggling, right of Stop, which stays where Start was. */
@Composable
private fun RoundPanel(
    game: LiveGame,
    g: ControlsView,
    textScale: Float,
    onPlaced: (WizardStep, Rect) -> Unit,
    margin: Dp,
    height: Dp,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = margin), Arrangement.spacedBy(GAP), Alignment.CenterVertically) {
        Box(Modifier.weight(1f))
        StartOrStop(game, g, if (margin > GAP) START_SIZE_LARGE else START_SIZE, onPlaced)
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
            if (g.round.phase == RoundPhase.STARTING) return@Column
            // As large as the clock, the score and a milestone fit over each other.
            val most = with(LocalDensity.current) { (height / STACK_LINES).toSp() }.value
            val clockSp = minOf(PANEL_TEXT_SP * textScale, most)
            RoundStats(g, clockSp)
            // The room a milestone hangs in.
            Spacer(Modifier.height(with(LocalDensity.current) { (clockSp * MILESTONE_SHARE * (LINE_HEIGHT + STICKER_BELOW_EM)).sp.toDp() }))
        }
    }
}

private const val PANEL_TEXT_SP = 84f

/** The score's and a milestone's largest text size, as a share of the clock's. */
private const val SCORE_SHARE = 0.75f
private const val MILESTONE_SHARE = 1f

/** The multiplier's, under the score. */
private const val MULTIPLIER_SHARE = 0.6f
private const val LINE_HEIGHT = 1.15f

/** Room under a milestone's line of text for the rim of letters like "p", in text sizes. */
private const val STICKER_BELOW_EM = 0.13f

/** The height of the clock, the score, the multiplier and a milestone together, in clock text sizes; the clock's arrow makes its line taller. */
private const val STACK_LINES =
    (1f + SCORE_SHARE + MULTIPLIER_SHARE + MILESTONE_SHARE) * LINE_HEIGHT + MILESTONE_SHARE * STICKER_BELOW_EM + 0.1f

/**
 * A round's numbers, all in one place: the clock (with an up arrow when it counts up), the score under it, then the
 * multiplier when there is one (its room is always kept, so nothing moves), and under that the milestones as they come. The clock is [clockSp] large, or as large as there is room for.
 */
@Composable
internal fun RoundStats(
    g: ControlsView,
    clockSp: Float,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier) {
        val width = maxWidth
        Column(horizontalAlignment = Alignment.End) {
            if (g.round.phase != RoundPhase.OVER) {
                val clock = formatClock(g.round.clockSec.toDouble())
                val text = if (g.round.timed) clock else "$clock \u2191"
                OutlinedText(text, fitted(text, width, clockSp))
            }
            val points = "${g.summary.totalScore} pts"
            OutlinedText(points, fitted(points, width, clockSp * SCORE_SHARE))
            val none = g.multiplier <= 1
            Box(if (none) Modifier.alpha(0f).clearAndSetSemantics {} else Modifier) {
                OutlinedText("${g.multiplier}x", (clockSp * MULTIPLIER_SHARE).sp)
            }
            Milestone(g, clockSp)
        }
    }
}

/**
 * Before a round: faded zeros where [RoundStats] will have the clock and the score, so the targets are not set under them.
 * The score has the digits a round's score usually gets to. Nothing for TalkBack, and touches go through to the picture.
 */
@Composable
internal fun RoundStatsPlaceholder(
    g: ControlsView,
    clockSp: Float,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.alpha(PLACEHOLDER_ALPHA).clearAndSetSemantics {}) {
        val clock = if (g.round.drillSec == 0) "0:00 \u2191" else "0:00"
        val points = "00000 pts"
        val width = maxWidth
        Column(horizontalAlignment = Alignment.End) {
            OutlinedText(clock, fitted(clock, width, clockSp))
            OutlinedText(points, fitted(points, width, clockSp * SCORE_SHARE))
        }
    }
}

private const val PLACEHOLDER_ALPHA = 0.55f

/**
 * A milestone ("10 throws") that slides out from under the score and the multiplier, stays a moment and slides back up. It is as large as
 * the clock, to be read from where one juggles.
 * It hangs below without taking room, so the score does not move.
 */
@Composable
private fun Milestone(
    g: ControlsView,
    clockSp: Float,
) {
    val popup = g.popup
    val last = remember { arrayOfNulls<ArcadePopup>(1) } // what it says on its way back up
    if (popup != null) last[0] = popup
    AnimatedVisibility(
        visible = popup != null,
        enter = slideInVertically(tween(SLIDE_MS)) { -it },
        exit = slideOutVertically(tween(SLIDE_MS)) { -it },
        modifier =
            Modifier
                .layout { measurable, constraints ->
                    val card = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                    layout(card.width, 0) { card.place(0, 0) }
                }.clipToBounds(), // out from under the score's edge, not over it
    ) {
        val shown = last[0] ?: return@AnimatedVisibility
        val text = milestoneText(shown)
        BoxWithConstraints(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
            val size = measuredFit(text, maxWidth, clockSp * MILESTONE_SHARE, STICKER_RIM_EM)
            val (side, below) =
                with(LocalDensity.current) { (size.toPx() * STICKER_RIM_EM / 2).toDp() to (size.toPx() * STICKER_BELOW_EM).toDp() }
            Box(Modifier.padding(start = side, end = side, bottom = below)) { StickerText(text, size) }
        }
    }
}

/** Mint text like a sticker: a thick white border around the letters, and a thin dark rim around that. */
@Composable
private fun StickerText(
    text: String,
    size: TextUnit,
) {
    val style = LocalTextStyle.current.copy(fontSize = size, lineHeight = size * LINE_HEIGHT, fontWeight = FontWeight.Bold)
    val sizePx = with(LocalDensity.current) { size.toPx() }
    Box {
        for ((color, em) in listOf(STICKER_RIM to STICKER_RIM_EM, Color.White to STICKER_BORDER_EM)) {
            Text(
                text,
                Modifier.clearAndSetSemantics {},
                color = color,
                style = style.copy(drawStyle = Stroke(width = sizePx * em, join = StrokeJoin.Round)),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Visible, // the line goes past the letters' own width
            )
        }
        Text(text, color = STICKER_MINT, style = style, maxLines = 1, softWrap = false)
    }
}

/** [START_COLOR], darker, to stand out from the white border. */
private val STICKER_MINT = Color(0xFF009E72)
private val STICKER_RIM = Color(0xFF101418)

/**
 * The widths of the lines drawn under the letters, in text sizes; half of each shows outside them, the rim past the border.
 * The border is just wide enough to fill an "o", so the rim does not show inside it.
 */
private const val STICKER_RIM_EM = 0.32f
private const val STICKER_BORDER_EM = 0.23f

private const val SLIDE_MS = 280

internal fun milestoneText(p: ArcadePopup): String =
    when (p.kind) {
        ArcadeKind.TOSSES -> "${p.count} throws"
        ArcadeKind.STREAK -> "${p.count}x points"
        ArcadeKind.GROOVE -> "${p.count} on tempo"
    }

/** White text with a thin dark outline, so it floats on the picture and still reads on a white wall. */
@Composable
private fun OutlinedText(
    text: String,
    size: TextUnit,
) {
    val style = LocalTextStyle.current.copy(fontSize = size, lineHeight = size * LINE_HEIGHT, fontWeight = FontWeight.Bold)
    // Half of the line is under the letters.
    val linePx = with(LocalDensity.current) { maxOf(OUTLINE_MIN.toPx(), size.toPx() * OUTLINE_EM) }
    val outline = style.copy(drawStyle = Stroke(width = linePx, join = StrokeJoin.Round))
    Box {
        Text(
            text,
            Modifier.clearAndSetSemantics {},
            color = Color.Black,
            style = outline,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Visible, // the line goes past the letters' own width
        )
        Text(text, color = Color.White, style = style, maxLines = 1, softWrap = false)
    }
}

private val OUTLINE_MIN = 1.5.dp
private const val OUTLINE_EM = 0.045f

/**
 * Like [fitted], but by the text's real width, so it gets as large as it can. [extraEm]: more width it needs, in text sizes.
 * It reckons in pixels: with a large system font, half the sp is more than half the size.
 */
@Composable
private fun measuredFit(
    text: String,
    width: Dp,
    maxSp: Float,
    extraEm: Float,
): TextUnit {
    val measurer = rememberTextMeasurer()
    val style = LocalTextStyle.current.copy(fontSize = maxSp.sp, fontWeight = FontWeight.Bold)
    val maxPx = with(LocalDensity.current) { maxSp.sp.toPx() }
    val fullPx = measurer.measure(text, style, softWrap = false, maxLines = 1).size.width + maxPx * extraEm
    val roomPx = with(LocalDensity.current) { width.toPx() }
    // A little less than fits, because letter widths do not shrink exactly with the size.
    return if (fullPx <= roomPx) maxSp.sp else with(LocalDensity.current) { (maxPx * roomPx / fullPx * 0.98f).toSp() }
}

/** [maxSp], or less when [text] in bold would not fit in [width]. */
@Composable
private fun fitted(
    text: String,
    width: Dp,
    maxSp: Float,
): TextUnit {
    val most = with(LocalDensity.current) { (width / (text.length * BOLD_CHAR_WIDTH)).toSp() }
    return if (most.value < maxSp) most else maxSp.sp
}

/** A bold character's width as a share of the text size, on the safe side for digits and lower case. */
private const val BOLD_CHAR_WIDTH = 0.6f

/** One column of a bar beside the picture, spread over its height; it scrolls in a window too short for it. */
@Composable
private fun Bar(
    modifier: Modifier,
    centered: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxHeight().systemGestureExclusion()) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(vertical = BAR_PADDING),
            verticalArrangement = if (centered) Arrangement.Center else Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content,
        )
    }
}

@Composable
private fun SetupControls(
    game: LiveGame,
    g: ControlsView,
    openMenu: () -> Unit,
    openHistory: () -> Unit,
) {
    val balls = g.options.ballCount
    IconControl(ControlIcons.Settings, "Settings", "Settings", onClick = openMenu)
    IconControl(ControlIcons.History, "History", "Round history", onClick = openHistory)
    val pattern = g.options.pattern
    val spoken = "Balls: $balls. Tap to change." + if (pattern.isEmpty()) "" else " Pattern: $pattern."
    IconControl(ControlIcons.balls(balls), "$balls balls", spoken, detail = pattern) {
        game.changeOptions { it.copy(ballCount = nextBallCount(it.ballCount)) }
    }
    val sec = g.round.drillSec
    // The clock for a timed round, an infinity sign for an untimed run.
    val length = if (sec == 0) "\u221E" else formatClock(sec.toDouble())
    IconControl(ControlIcons.Timer, length, "Round length: ${drillLabel(sec)}. Tap to change.") { game.cycleDrill() }
}

/** The ball count after [now], and the first one again after the last. */
internal fun nextBallCount(now: Int): Int = BALL_COUNTS[(BALL_COUNTS.indexOf(now) + 1) % BALL_COUNTS.size]

@Composable
private fun EditControl(
    game: LiveGame,
    g: ControlsView,
    onPlaced: (WizardStep, Rect) -> Unit,
) {
    val editing = g.editMode != EditMode.OFF
    IconControl(
        ControlIcons.Edit,
        if (editing) "Done" else "Edit targets",
        if (editing) "Done, edit targets" else "Edit targets", // starts with the label on the screen
        Modifier.onGloballyPositioned { onPlaced(WizardStep.ADJUST, it.boundsInRoot()) },
        TARGET_CONTROL,
        editing,
    ) { game.setEditMode(if (editing) EditMode.OFF else EditMode.TARGETS) }
}

@Composable
private fun SuggestControl(
    game: LiveGame,
    onPlaced: (WizardStep, Rect) -> Unit,
) {
    IconControl(
        ControlIcons.Suggest,
        "Suggest",
        "Suggest targets",
        Modifier.onGloballyPositioned { onPlaced(WizardStep.SUGGEST, it.boundsInRoot()) },
        TARGET_CONTROL,
    ) { game.suggestTargets() }
}

/**
 * A line icon over a short label. TalkBack reads [description] instead; [selected], when not null, makes it a toggle.
 * [detail], when not empty, is a second line that makes the control taller; one too long for it ends in "...".
 */
@Composable
private fun IconControl(
    icon: ImageVector,
    label: String,
    description: String,
    modifier: Modifier = Modifier,
    size: DpSize = ICON_CONTROL,
    selected: Boolean? = null,
    detail: String = "",
    onClick: () -> Unit,
) {
    val press =
        if (selected == null) {
            Modifier.clickable(role = Role.Button, onClick = onClick)
        } else {
            Modifier.toggleable(value = selected, role = Role.Switch, onValueChange = { onClick() })
        }
    Column(
        modifier
            .then(if (detail.isEmpty()) Modifier.size(size) else Modifier.width(size.width).heightIn(min = size.height))
            .clip(RoundedCornerShape(CONTROL_CORNER))
            .then(press)
            .semantics { contentDescription = description }
            .then(if (detail.isEmpty()) Modifier else Modifier.padding(DETAIL_PADDING)), // clear of the round corners
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val on = selected == true
        Box(
            Modifier.size(36.dp).background(if (on) Color.White else Color.Transparent, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, contentDescription = null, tint = if (on) Color.Black else Color.White, modifier = Modifier.size(26.dp)) }
        Text(
            label,
            color = Color.White,
            fontSize = 13.sp,
            lineHeight = 16.sp,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.clearAndSetSemantics {}, // the description says it
        )
        if (detail.isNotEmpty()) {
            Text(
                detail,
                color = SOFT,
                fontSize = 13.sp,
                lineHeight = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
    }
}

private val DETAIL_PADDING = 4.dp

/** Basic, Beat and Sniper, as a camera app lists Photo and Video. */
@Composable
private fun ModeButtons(
    game: LiveGame,
    g: ControlsView,
) {
    for (m in RoundMode.entries) {
        val on = g.options.roundMode == m
        Box(
            Modifier
                .size(MODE_SIZE)
                .clip(RoundedCornerShape(14.dp))
                .selectable(selected = on, role = Role.RadioButton) { game.setRoundMode(m) }
                .semantics { contentDescription = "Mode: ${m.code}" },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                m.code.uppercase(),
                color = if (on) Color.White else DIM,
                fontSize = 14.sp,
                fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
    }
}

/** Start, or in the same place and size Stop; nothing once a round is ending. Start's state is the ball count. */
@Composable
private fun StartOrStop(
    game: LiveGame,
    g: ControlsView,
    size: DpSize,
    onPlaced: (WizardStep, Rect) -> Unit,
) {
    when (g.round.phase) {
        RoundPhase.IDLE -> {
            val balls = "${g.options.ballCount} balls"
            RoundButton(
                "Start",
                START_COLOR,
                size,
                Modifier
                    .onGloballyPositioned { onPlaced(WizardStep.START, it.boundsInRoot()) }
                    .semantics { stateDescription = balls },
            ) { game.startRound() }
        }
        RoundPhase.STARTING, RoundPhase.RUNNING -> RoundButton("Stop", Color.White, size, square = true) { game.stopRound() }
        RoundPhase.ENDING, RoundPhase.OVER -> Unit
    }
}

@Composable
private fun RoundButton(
    label: String,
    color: Color,
    size: DpSize,
    modifier: Modifier = Modifier,
    square: Boolean = false,
    onClick: () -> Unit,
) {
    val large = size == START_SIZE_LARGE
    Column(
        modifier
            .size(size)
            .clip(RoundedCornerShape(if (large) 26.dp else START_CORNER))
            .background(color)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (square) Box(Modifier.size(20.dp).background(Color.Black, RoundedCornerShape(4.dp)))
        Text(
            label,
            color = Color.Black,
            fontSize = if (large) 24.sp else 18.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

/**
 * A panel over the left of the screen with a list of settings; the rest still shows, and a tap there closes it, as Back
 * and the cross do. Not a bottom sheet: no swipe on the list can close it.
 */
@Composable
internal fun SidePanel(
    title: String,
    close: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(onBack = close)
    Box(Modifier.fillMaxSize()) {
        // For touch only: TalkBack has the cross.
        Box(Modifier.fillMaxSize().background(Color(0x4D000000)).pointerInput(close) { detectTapGestures { close() } })
        Surface(
            color = Color(0xF7000000),
            contentColor = Color.White,
            modifier =
                Modifier
                    .widthIn(max = 460.dp)
                    .fillMaxSize()
                    .systemGestureExclusion()
                    .semantics {
                        paneTitle = title
                        isTraversalGroup = true
                        traversalIndex = -1f // before the controls it covers
                    },
        ) {
            Column(Modifier.imePadding().padding(start = 24.dp, end = 24.dp, top = GAP)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f).semantics { heading() }, fontSize = 20.sp, fontWeight = FontWeight.Medium)
                    IconButton(onClick = close, modifier = Modifier.size(TOUCH_MIN)) {
                        Icon(ControlIcons.Close, contentDescription = "Close settings")
                    }
                }
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = GAP),
                    verticalArrangement = Arrangement.spacedBy(GAP),
                    content = content,
                )
            }
        }
    }
}
