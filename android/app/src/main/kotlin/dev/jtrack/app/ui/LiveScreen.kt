package dev.jtrack.app.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jtrack.app.CameraAccess
import dev.jtrack.app.capture.shutterStep
import dev.jtrack.app.capture.shutterText
import dev.jtrack.app.pipeline.ControlsView
import dev.jtrack.app.pipeline.EditMode
import dev.jtrack.app.pipeline.GameView
import dev.jtrack.app.pipeline.HudState
import dev.jtrack.app.pipeline.LiveGame
import dev.jtrack.app.pipeline.LivePipeline
import dev.jtrack.app.pipeline.LiveView
import dev.jtrack.app.pipeline.RoundView
import dev.jtrack.app.pipeline.ShownRound
import dev.jtrack.app.settings.AppPrefs
import dev.jtrack.app.settings.BEEP_DELAY_STEP_MS
import dev.jtrack.app.settings.COUNTDOWN_CHOICES_S
import dev.jtrack.app.settings.DETECT_CHOICES_PER_SEC
import dev.jtrack.app.settings.MAX_BEEP_DELAY_MS
import dev.jtrack.app.settings.PREVIEW_CHOICES_PER_SEC
import dev.jtrack.app.settings.THREAD_CHOICES
import dev.jtrack.app.settings.TextSize
import dev.jtrack.app.ui.dashboard.RoundDashboard
import dev.jtrack.app.ui.history.HistoryScreen
import dev.jtrack.core.detect.ballColorNames
import dev.jtrack.core.game.BALL_COUNTS
import dev.jtrack.core.game.FLASH_SEC
import dev.jtrack.core.game.MAX_PATTERN_LENGTH
import dev.jtrack.core.game.MISS_MARKER_SEC
import dev.jtrack.core.game.POPUP_SEC
import dev.jtrack.core.game.RIPPLE_GROWTH
import dev.jtrack.core.game.RIPPLE_SEC
import dev.jtrack.core.game.RoundMode
import dev.jtrack.core.game.RoundPhase
import dev.jtrack.core.game.StatsSummary
import dev.jtrack.core.game.TrailStyle
import dev.jtrack.core.game.drillLabel
import dev.jtrack.core.game.fadeAlpha
import dev.jtrack.core.game.formatClock
import dev.jtrack.core.track.TrackStatus
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.math.roundToInt

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGame(
    g: GameView,
    mirrored: Boolean,
    scale: Float,
    left: Float,
    top: Float,
    drawW: Float,
    trackerAids: Boolean,
) {
    fun mx(x: Double): Float = if (mirrored) left + drawW - (x * scale).toFloat() else left + (x * scale).toFloat()

    fun my(y: Double): Float = top + (y * scale).toFloat()
    drawTrails(g.trails, scale) { Offset(mx(it.xPx), my(it.yPx)) }
    g.targets?.let { t ->
        // With the metronome's tick the circles light up and swell a little, as on the web (display only).
        val pulse = g.beatPulse.toFloat()
        for (c in listOf(t.left, t.right)) {
            val center = Offset(mx(c.xPx), my(c.yPx))
            val radius = (c.radiusPx * scale).toFloat() * (1 + PULSE_SWELL * pulse)
            if (pulse > 0f) drawCircle(TARGET_COLOR.copy(alpha = PULSE_FILL_ALPHA * pulse), radius, center)
            drawCircle(TARGET_COLOR, radius, center, style = Stroke(width = 3f))
        }
    }
    for (m in g.marks) {
        drawCircle(Color.White.copy(alpha = m.alpha.toFloat()), 7f, Offset(mx(m.xPx), my(m.yPx)))
    }
    // The tracker's rings are debug drawing, as on the web: only with the tracker details.
    for (tr in if (trackerAids) g.tracks else emptyList()) {
        if (tr.status == TrackStatus.TENTATIVE) continue
        val color = classColors.getOrElse(tr.classId) { Color.Yellow }
        drawCircle(color, (tr.sizePx * scale / 2).toFloat(), Offset(mx(tr.xPx), my(tr.yPx)), style = Stroke(width = 4f))
    }
    for (a in g.feedback) {
        val e = a.entry
        val flash = fadeAlpha(a.ageSec, FLASH_SEC).toFloat()
        val center = Offset(mx(e.targetXPx), my(e.targetYPx))
        val radius = (e.radiusPx * scale).toFloat()
        if (flash > 0f) {
            // The whole circle flashes (blue for a hit, orange for a miss) with a white outline.
            val fill = if (e.hit) HIT_COLOR else MISS_COLOR
            drawCircle(fill.copy(alpha = flash * FLASH_FILL_ALPHA), radius, center)
            drawCircle(Color.White.copy(alpha = flash), radius, center, style = Stroke(width = 4f))
        }
        val rippleLeft = fadeAlpha(a.ageSec, RIPPLE_SEC).toFloat()
        if (g.options.metronomeRipple && e.onTempo && rippleLeft > 0f) {
            // A ring grows out of a hit made on tempo.
            val grown = radius * (1 + (RIPPLE_GROWTH - 1) * (a.ageSec / RIPPLE_SEC)).toFloat()
            drawCircle(RIPPLE_COLOR.copy(alpha = rippleLeft * RIPPLE_ALPHA), grown, center, style = Stroke(width = RIPPLE_STROKE_PX))
        }
        val dot = fadeAlpha(a.ageSec, MISS_MARKER_SEC).toFloat()
        if (dot > 0f) {
            val peak = Offset(mx(e.peakXPx), my(e.peakYPx))
            if (e.hit) {
                drawCircle(Color.White.copy(alpha = dot), 8f, peak)
                drawCircle(Color.Black.copy(alpha = dot), 8f, peak, style = Stroke(width = 2f))
            } else {
                // A cross for a miss, so hit and miss differ by shape as well as color.
                val arm = 10f
                for (sign in listOf(-1f, 1f)) {
                    val a = Offset(peak.x - arm, peak.y - arm * sign)
                    val b = Offset(peak.x + arm, peak.y + arm * sign)
                    drawLine(Color.Black.copy(alpha = dot), a, b, strokeWidth = 8f)
                    drawLine(Color.White.copy(alpha = dot), a, b, strokeWidth = 4f)
                }
            }
        }
        val popup = fadeAlpha(a.ageSec, POPUP_SEC).toFloat()
        if (e.hit && e.showScore && popup > 0f) {
            // The score rises by a target radius over its life.
            val rise = radius * (a.ageSec / POPUP_SEC).toFloat()
            drawContext.canvas.nativeCanvas.drawText(
                e.score.toString(),
                center.x,
                center.y - rise,
                scorePaint.apply { alpha = (popup * 255).toInt() },
            )
        }
    }
}

private val TARGET_COLOR = Color(0xFF00E0A0)
private const val PULSE_FILL_ALPHA = 0.2f
private const val PULSE_SWELL = 0.04f
private const val RIPPLE_STROKE_PX = 5f
private const val RIPPLE_ALPHA = 0.8f
private val RIPPLE_COLOR = Color(0xFF88CCFF)

private val scorePaint =
    android.graphics.Paint().apply {
        color = android.graphics.Color.WHITE
        textSize = 64f
        textAlign = android.graphics.Paint.Align.CENTER
        isAntiAlias = true
        isFakeBoldText = true
        setShadowLayer(6f, 0f, 0f, android.graphics.Color.BLACK)
    }

private const val PERCENT = 100.0

private const val FLASH_FILL_ALPHA = 0.6f

// Blue and orange stay apart for color-blind players (red against green does not); a miss also gets a cross.
private val HIT_COLOR = Color(0xFF2E9BFF)
private val MISS_COLOR = Color(0xFFFF9500)

private val classColors =
    listOf(
        Color.Red,
        Color.Green,
        Color(0xFF5078FF),
        Color.Gray,
        Color(0xFFB450FF),
        Color.White,
        Color(0xFF64DCFF),
    )

/** Whether the app may use the camera, and the two ways to get it. */
class CameraRequest(
    val access: CameraAccess,
    val ask: () -> Unit,
    val openAppSettings: () -> Unit,
)

/** The live camera picture (mirrored like a selfie, display only), the overlays and the controls, in the posture's layout. */
@Composable
fun LiveScreen(
    pipeline: LivePipeline,
    camera: CameraRequest,
    posture: Posture,
) {
    // A new one with every camera picture: read it only while drawing, or the whole screen composes again each time.
    val view = pipeline.view.collectAsStateWithLifecycle()
    val shown = remember { derivedStateOf { view.value?.game?.controls() } }.value
    val hud by pipeline.hud.collectAsStateWithLifecycle()
    val savedRound by pipeline.savedRound.collectAsStateWithLifecycle()
    val shownRound by pipeline.shownRound.collectAsStateWithLifecycle()
    var sheetOpen by remember { mutableStateOf(false) }
    var historyOpen by remember { mutableStateOf(false) }
    val historyNote by pipeline.historyNote.collectAsStateWithLifecycle()

    // The setup wizard shows while the setup is unfinished, from the first frame; a round, or Skip, ends it.
    var wizardOn by remember { mutableStateOf<Boolean?>(null) }
    var propped by remember { mutableStateOf(false) } // kept here, so a fold does not repeat the step
    if (wizardOn == null && shown != null) wizardOn = !shown.hasTargets
    if (shown != null && shown.round.phase != RoundPhase.IDLE && wizardOn == true) wizardOn = false
    val editing = shown != null && shown.editMode != EditMode.OFF
    var edited by remember { mutableStateOf(false) } // Edit targets has been on during the tutorial
    if (wizardOn == true && editing) edited = true
    // The saved setup has loaded after the first frame, so no tutorial.
    if (wizardOn == true && shown != null && shown.setupRestored && !propped && !edited) wizardOn = false
    val textScale = (shown?.options ?: pipeline.game.options()).prefs.textSize.scale // the history opens without a picture too

    // After a reset the tutorial starts again, once the screen's copy of the game has lost its targets too.
    var resetting by remember { mutableStateOf(false) }
    if (resetting && shown != null && !shown.hasTargets) {
        resetting = false
        propped = false
        edited = false
        wizardOn = true
    }
    val tutorialStep =
        shown
            ?.takeIf { wizardOn == true && it.round.phase == RoundPhase.IDLE }
            ?.let { wizardStep(it.hasTargets, propped, it.markCount, editing, edited) }
    SideEffect { pipeline.game.tutorialOn = tutorialStep != null }
    // Where the button of each tutorial step is, in root pixels.
    val buttonAt = remember { mutableStateMapOf<WizardStep, Rect>() }
    val placed = { step: WizardStep, bounds: Rect -> buttonAt[step] = bounds }

    val closeSummary = {
        pipeline.game.dismissRound()
        pipeline.refreshView() // the camera may be stopped, and then no frame would take the card away
    }
    // Back ends a countdown or a round as Stop does and closes the summary; between rounds it leaves the app. What is
    // open on top (the settings, the history) has its own Back, which comes first.
    val phase = shown?.round?.phase ?: RoundPhase.IDLE
    BackHandler(enabled = phase != RoundPhase.IDLE) {
        // In the moment before the summary shows, Back does nothing: a second press must not leave the app.
        if (phase == RoundPhase.OVER) closeSummary() else pipeline.game.stopRound()
    }

    /** The picture with what is drawn over it; [railClear] keeps the text on it out from under a rail on the picture. */
    @Composable
    fun Picture(
        modifier: Modifier,
        railClear: Dp,
    ) {
        val inRound = phase == RoundPhase.STARTING || phase == RoundPhase.RUNNING || phase == RoundPhase.ENDING
        val slowIcon = inRound && hud.warning != null
        Box(modifier.background(Color.Black)) {
            VideoCanvas(pipeline, view, Modifier)
            Hud(
                hud,
                shown,
                shown?.options?.hudVisible ?: false,
                inRound,
                textScale,
                Modifier.padding(start = 8.dp, top = 8.dp, end = 8.dp + railClear, bottom = 8.dp),
            )
            shown?.let {
                RoundOverlay(closeSummary, it, savedRound, shownRound, textScale, railClear, Modifier.fillMaxSize())
                it.message?.let { m ->
                    // Clear of the slow icon on the left, or of the warning's line.
                    val start = if (slowIcon) SLOW_ICON_SIZE * textScale + 32.dp else 12.dp
                    val top = if (!slowIcon && (hud.warning != null || hud.error != null)) 52.dp else 12.dp
                    Message(m, textScale, Modifier.align(Alignment.TopCenter).padding(start = start, top = top, end = 12.dp + railClear))
                }
                tutorialStep?.let { step ->
                    Tutorial(
                        pipeline.game,
                        step,
                        it.markCount,
                        textScale,
                        { propped = true },
                        { wizardOn = false },
                        Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp + railClear, bottom = 12.dp),
                    )
                }
            }
        }
    }

    val openMenu = { sheetOpen = true }
    // Clear of the camera hole: nothing to press or read is under it. The system bars count only in split screen, where
    // they stay; full screen they come and go (a sheet can bring them up), which must not move the picture.
    val split = LocalActivity.current?.isInMultiWindowMode == true
    val cutout = if (split) WindowInsets.displayCutout.union(WindowInsets.systemBars) else WindowInsets.displayCutout
    Box(Modifier.fillMaxSize().background(Color.Black).windowInsetsPadding(cutout)) {
        when (posture.layout) {
            Layout.COVER ->
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val fits = maxHeight >= RAIL_COLUMN_HEIGHT + RAIL_MARGIN * 2
                    val rail = if (fits) Rail.COLUMN else Rail.TWO_COLUMNS
                    val railWidth = if (fits) START_SIZE else TOUCH_MIN * 2 + GAP
                    Picture(Modifier.fillMaxSize(), railWidth + RAIL_MARGIN * 2)
                    shown?.let {
                        val place = Modifier.align(Alignment.CenterEnd).padding(RAIL_MARGIN)
                        Controls(pipeline.game, it, openMenu, rail, placed, place)
                    }
                }
            Layout.INNER ->
                Row(Modifier.fillMaxSize()) {
                    Picture(Modifier.weight(1f).fillMaxHeight(), 0.dp)
                    shown?.let {
                        Row(
                            Modifier.width(SIDE_PANEL_WIDTH).fillMaxHeight().padding(RAIL_MARGIN),
                            horizontalArrangement = Arrangement.spacedBy(GAP),
                        ) {
                            StatsPanel(it, textScale, Modifier.weight(1f))
                            Controls(pipeline.game, it, openMenu, Rail.COLUMN, placed, Modifier)
                        }
                    }
                }
            Layout.TABLETOP ->
                Column(Modifier.fillMaxSize()) {
                    // The picture fills the half above the hinge; the controls and stats the half below.
                    // Clamped, in case the hinge lies outside the window (split screen): both halves stay usable.
                    val screenDp = LocalConfiguration.current.screenHeightDp.dp
                    val topDp =
                        with(LocalDensity.current) { (posture.hingeTopPx - cutout.getTop(this)).toDp() }.coerceIn(
                            screenDp * 0.25f,
                            screenDp * 0.75f,
                        )
                    Picture(Modifier.height(topDp).fillMaxWidth(), 0.dp)
                    shown?.let {
                        Row(Modifier.weight(1f).fillMaxWidth().padding(RAIL_MARGIN), horizontalArrangement = Arrangement.spacedBy(GAP)) {
                            StatsPanel(it, textScale, Modifier.weight(1f))
                            Controls(pipeline.game, it, openMenu, Rail.ROW, placed, Modifier)
                        }
                    }
                }
        }
        tutorialStep?.let { StepPointer(it, editing, buttonAt, below = posture.layout == Layout.TABLETOP) }
        val resetApp = {
            pipeline.game.resetApp()
            pipeline.refreshView() // also with the camera stopped
            resetting = true
            sheetOpen = false
        }
        shown?.let {
            if (sheetOpen) {
                SettingsSheet(pipeline, it, resetApp, { historyOpen = true }) { sheetOpen = false }
            }
        }
        if (camera.access != CameraAccess.GRANTED) {
            val place = Modifier.align(Alignment.Center).padding(RAIL_MARGIN)
            CameraAccessCard(camera.access, camera.ask, camera.openAppSettings, { historyOpen = true }, place)
        }
        if (historyOpen) {
            // Kept here too: without the camera there is no picture whose copy of the settings would change.
            var charts by remember {
                mutableStateOf(
                    pipeline.game
                        .options()
                        .prefs.historyCharts,
                )
            }
            var thumbnails by remember {
                mutableStateOf(
                    pipeline.game
                        .options()
                        .prefs.historyThumbnails,
                )
            }
            HistoryScreen(
                pipeline.history,
                historyNote,
                textScale,
                pipeline::exportHistory,
                pipeline::importHistory,
                { historyOpen = false },
                Modifier.fillMaxSize(),
                charts = charts,
                thumbnails = thumbnails,
                onChart = { id, on ->
                    charts = if (on) charts + id else charts - id
                    pipeline.game.changeOptions { it.copy(prefs = it.prefs.copy(historyCharts = charts)) }
                    pipeline.refreshView() // also with the camera stopped
                },
                onThumbnails = { on ->
                    thumbnails = on
                    pipeline.game.changeOptions { c -> c.copy(prefs = c.prefs.copy(historyThumbnails = on)) }
                    pipeline.refreshView() // also with the camera stopped
                },
            )
        }
    }
}

/** Points at the rail button the tutorial's [step] is about, if it has one; [buttonAt] says where the buttons are. */
@Composable
private fun StepPointer(
    step: WizardStep,
    editing: Boolean,
    buttonAt: Map<WizardStep, Rect>,
    below: Boolean,
) {
    val at = buttonAt[step] ?: return
    when (step) {
        WizardStep.PROP, WizardStep.THROW -> Unit
        WizardStep.SUGGEST -> ButtonPointer(at, Icons.Default.Star, "Tap Suggest targets", below)
        WizardStep.ADJUST ->
            ButtonPointer(at, Icons.Default.Edit, if (editing) "Tap again when done" else "Tap Edit targets", below)
        WizardStep.START -> ButtonPointer(at, Icons.Default.PlayArrow, "Tap Start", below)
    }
}

/** A round's clock, score, hits and streak, beside or under the picture when it has a panel; empty between rounds. */
@Composable
private fun StatsPanel(
    g: ControlsView,
    textScale: Float,
    modifier: Modifier,
) {
    val r = g.round
    val s = g.summary
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(GAP)) {
        if (r.phase == RoundPhase.IDLE || r.phase == RoundPhase.STARTING) return@Column
        if (r.phase != RoundPhase.OVER) {
            val clock = formatClock(r.clockSec.toDouble())
            Text(if (r.timed) clock else "$clock \u2191", color = Color.White, fontSize = 36.sp * textScale, fontWeight = FontWeight.Bold)
        }
        Text("${s.totalScore} pts", color = Color.White, fontSize = 28.sp * textScale, fontWeight = FontWeight.Bold)
        Text("${s.hits}/${s.scored} hits", color = Color.White, fontSize = 18.sp * textScale)
        Text("streak ${s.streak}, best ${s.bestStreak}", color = Color.White, fontSize = 18.sp * textScale)
    }
}

/** The picture with what is drawn on it, and the touch editing of the setup. A new [view] only draws again. */
@Composable
private fun VideoCanvas(
    pipeline: LivePipeline,
    view: State<LiveView?>,
    modifier: Modifier,
) {
    val hasPicture by remember { derivedStateOf { view.value != null } }
    if (!hasPicture) return
    Canvas(
        modifier
            .fillMaxSize()
            .semantics {
                contentDescription =
                    "Camera picture with the targets. Drag a circle to move it; hold still to reset the targets."
            }.systemGestureExclusion()
            .pointerInput(Unit) {
                val tolPx = 24.dp.toPx()
                val slopPx = viewConfiguration.touchSlop
                var lastTapAt = 0L
                var lastTapPos = Offset.Zero

                fun toVideo(p: Offset): Pair<Double, Double>? {
                    val cur = view.value ?: return null
                    val scale = minOf(size.width.toFloat() / cur.uprightWidthPx, size.height.toFloat() / cur.uprightHeightPx)
                    val drawW = cur.uprightWidthPx * scale
                    val left = (size.width - drawW) / 2
                    val top = (size.height - cur.uprightHeightPx * scale) / 2
                    val x = if (cur.mirrored) left + drawW - p.x else p.x - left
                    return Pair((x / scale).toDouble(), ((p.y - top) / scale).toDouble())
                }
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val cur = view.value
                    val v2 = toVideo(down.position)
                    if (cur != null && v2 != null) {
                        val scale = minOf(size.width.toFloat() / cur.uprightWidthPx, size.height.toFloat() / cur.uprightHeightPx)
                        pipeline.game.pointerDown(v2.first, v2.second, (tolPx / scale).toDouble())
                    }
                    var startSpreadPx = 0f
                    var pinching = false
                    var twoDown = false
                    var moved = false
                    var longFired = false
                    var multi = false
                    val startedNs = System.nanoTime()
                    while (true) {
                        val canLong = !moved && !longFired && !multi
                        val event =
                            if (canLong) {
                                val leftMs = LONG_PRESS_MS - (System.nanoTime() - startedNs) / NS_PER_MS
                                withTimeoutOrNull(leftMs.coerceAtLeast(1L)) { awaitPointerEvent() }
                            } else {
                                awaitPointerEvent()
                            }
                        if (event == null) {
                            // Held still long enough: reset the targets, and ignore the rest of this touch.
                            longFired = true
                            pipeline.game.pointerCancel()
                            pipeline.game.longPress()
                            continue
                        }
                        val pressed = event.changes.filter { it.pressed }
                        if (longFired) {
                            event.changes.forEach { it.consume() }
                            if (pressed.isEmpty()) break
                            continue
                        }
                        if (pressed.size >= 2) multi = true
                        if (pressed.any { (it.position - down.position).getDistance() > slopPx }) moved = true
                        if (pressed.isEmpty()) {
                            if (pinching) pipeline.game.pinchEnd() else pipeline.game.pointerUp()
                            val upAt = event.changes.firstOrNull()?.uptimeMillis ?: down.uptimeMillis
                            if (!moved && !multi && upAt - down.uptimeMillis < TAP_MS) {
                                if (lastTapAt > 0 &&
                                    down.uptimeMillis - lastTapAt < DOUBLE_TAP_MS &&
                                    (down.position - lastTapPos).getDistance() < slopPx * 4
                                ) {
                                    lastTapAt = 0L
                                    pipeline.game.doubleTap()
                                } else {
                                    lastTapAt = upAt
                                    lastTapPos = down.position
                                }
                            }
                            break
                        }
                        if (pressed.size >= 2) {
                            val spread = (pressed[0].position - pressed[1].position).getDistance()
                            if (!twoDown) {
                                // Two fingers down (again): measure from here, so the radius does not jump.
                                twoDown = true
                                startSpreadPx = spread
                                if (!pinching) {
                                    pinching = true
                                    pipeline.game.pointerCancel()
                                }
                                pipeline.game.pinchBegin()
                            } else if (startSpreadPx > 1f) {
                                pipeline.game.pinchTo((spread / startSpreadPx).toDouble())
                            }
                        } else if (!pinching) {
                            val change = event.changes.firstOrNull { it.id == down.id } ?: pressed[0]
                            toVideo(change.position)?.let { pipeline.game.pointerMove(it.first, it.second) }
                        }
                        if (pressed.size < 2) twoDown = false
                        event.changes.forEach { it.consume() }
                    }
                }
            },
    ) {
        val v = view.value ?: return@Canvas
        val scale = minOf(size.width / v.uprightWidthPx, size.height / v.uprightHeightPx)
        val drawW = v.uprightWidthPx * scale
        val drawH = v.uprightHeightPx * scale
        val left = (size.width - drawW) / 2
        val top = (size.height - drawH) / 2

        // Mirroring is a display-only transform: the data stays in unmirrored pixels.
        fun mapX(x: Double): Float {
            val px = (x * scale).toFloat()
            return if (v.mirrored) left + drawW - px else left + px
        }
        // The bitmap is drawn unmirrored and flipped by scaling the canvas about the picture's center.
        scale(if (v.mirrored) -1f else 1f, 1f, Offset(left + drawW / 2, top + drawH / 2)) {
            drawImage(
                v.picture.asImageBitmap(),
                srcSize = IntSize(v.picture.width, v.picture.height),
                dstOffset = IntOffset(left.toInt(), top.toInt()),
                dstSize = IntSize(drawW.toInt(), drawH.toInt()),
            )
        }
        val g = v.game
        val trackerAids = g?.options?.hudVisible ?: true
        if (g != null) drawGame(g, v.mirrored, scale, left, top, drawW, trackerAids)
        if (g != null) drawPopups(g.popups)
        for (d in if (trackerAids) v.detections else emptyList()) {
            val xa = mapX(d.box.x1)
            val xb = mapX(d.box.x2)
            val color = classColors.getOrElse(d.classId) { Color.Yellow }
            drawRect(
                color,
                topLeft = Offset(minOf(xa, xb), top + (d.box.y1 * scale).toFloat()),
                size = Size(kotlin.math.abs(xb - xa), ((d.box.y2 - d.box.y1) * scale).toFloat()),
                style = Stroke(width = 3f),
            )
        }
    }
}

/** How the rail's buttons are laid out. */
private enum class Rail { COLUMN, TWO_COLUMNS, ROW }

/**
 * The controls as an icon rail on the right edge. Idle: start, the round length, suggest targets, edit targets,
 * reset, settings. During a round only Stop. [onPlaced] gets the place of the button a tutorial step points at.
 */
@Composable
private fun Controls(
    game: LiveGame,
    g: ControlsView,
    openMenu: () -> Unit,
    rail: Rail,
    onPlaced: (WizardStep, Rect) -> Unit,
    modifier: Modifier,
) {
    val start: @Composable () -> Unit = {
        when (g.round.phase) {
            RoundPhase.STARTING, RoundPhase.RUNNING -> RailButton(Icons.Default.Close, "Stop", size = START_SIZE) { game.stopRound() }
            RoundPhase.ENDING, RoundPhase.OVER -> Unit
            RoundPhase.IDLE ->
                Box(Modifier.onGloballyPositioned { onPlaced(WizardStep.START, it.boundsInRoot()) }) {
                    StartButton(g.options.ballCount) { game.startRound() }
                }
        }
    }
    val length: @Composable () -> Unit = {
        RailChip(drillChip(g.round.drillSec), "Round length: ${drillLabel(g.round.drillSec)}. Tap to change.") { game.cycleDrill() }
    }
    val suggest: @Composable () -> Unit = {
        Box(Modifier.onGloballyPositioned { onPlaced(WizardStep.SUGGEST, it.boundsInRoot()) }) {
            RailButton(Icons.Default.Star, "Suggest targets") { game.suggestTargets() }
        }
    }
    val edit: @Composable () -> Unit = {
        val editing = g.editMode != EditMode.OFF
        Box(Modifier.onGloballyPositioned { onPlaced(WizardStep.ADJUST, it.boundsInRoot()) }) {
            RailButton(Icons.Default.Edit, "Edit targets", selected = editing) {
                game.setEditMode(if (editing) EditMode.OFF else EditMode.TARGETS)
            }
        }
    }
    val settings: @Composable () -> Unit = { RailButton(Icons.Default.Menu, "Settings") { openMenu() } }

    val idle = g.round.phase == RoundPhase.IDLE
    val singles = listOf(start) + if (idle) listOf(length, suggest, edit, settings) else emptyList()
    val gap = Arrangement.spacedBy(GAP)
    if (rail == Rail.ROW) {
        Row(
            modifier.systemGestureExclusion().horizontalScroll(rememberScrollState()),
            horizontalArrangement = gap,
            verticalAlignment = Alignment.CenterVertically,
        ) { singles.forEach { it() } }
        return
    }
    Column(
        modifier.systemGestureExclusion().verticalScroll(rememberScrollState()),
        verticalArrangement = gap,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (rail == Rail.TWO_COLUMNS && idle) {
            start()
            // What the tutorial points at is on the left, where its label has room.
            Row(horizontalArrangement = gap) {
                suggest()
                length()
            }
            edit()
            settings()
        } else {
            singles.forEach { it() }
        }
    }
}

/** The round length on its chip: the clock for a timed round, an infinity sign for an untimed run. */
private fun drillChip(seconds: Int): String = if (seconds == 0) "\u221E" else formatClock(seconds.toDouble())

@Composable
private fun RailChip(
    text: String,
    description: String,
    onClick: () -> Unit,
) {
    FilledTonalButton(
        onClick = onClick,
        contentPadding = PaddingValues(0.dp),
        modifier = Modifier.size(TOUCH_MIN).semantics { contentDescription = description },
    ) {
        Text(text, fontSize = 13.sp)
    }
}

/** The Start countdown's number, the round clock and score, and the summary of a finished round. */
@Composable
private fun RoundOverlay(
    done: () -> Unit,
    g: ControlsView,
    savedRound: String?,
    shownRound: ShownRound?,
    textScale: Float,
    railClear: Dp,
    modifier: Modifier,
) {
    val r = g.round
    Box(modifier) {
        when (r.phase) {
            RoundPhase.STARTING ->
                Text(
                    r.startSecondsLeft.toString(),
                    color = Color.White,
                    fontSize = 160.sp * textScale,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.Center),
                )
            RoundPhase.RUNNING, RoundPhase.ENDING ->
                Column(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 12.dp, end = 12.dp + railClear)
                        .background(Color(0x99000000))
                        .padding(8.dp),
                    horizontalAlignment = Alignment.End,
                ) {
                    val clock = formatClock(r.clockSec.toDouble())
                    Text(
                        if (r.timed) clock else "$clock \u2191",
                        color = Color.White,
                        fontSize = 36.sp * textScale,
                        fontWeight = FontWeight.Bold,
                    )
                    Text("${g.summary.totalScore} pts", color = Color.White, fontSize = 24.sp * textScale)
                    Text("${g.summary.hits}/${g.summary.scored} hits", color = Color.White, fontSize = 16.sp * textScale)
                    Text("streak ${g.summary.streak}", color = Color.White, fontSize = 16.sp * textScale)
                }
            RoundPhase.OVER ->
                if (shownRound != null) {
                    RoundDashboard(shownRound, r.interruption, textScale, done, Modifier.fillMaxSize().padding(end = railClear))
                } else {
                    r.over?.let { RoundSummary(done, it, r, savedRound, textScale, Modifier.align(Alignment.Center)) }
                }
            RoundPhase.IDLE -> Unit
        }
    }
}

@Composable
private fun RoundSummary(
    done: () -> Unit,
    s: StatsSummary,
    r: RoundView,
    savedRound: String?,
    textScale: Float,
    modifier: Modifier,
) {
    Column(
        modifier.translucentCard().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("Round over", color = Color.White, fontSize = 28.sp * textScale, fontWeight = FontWeight.Bold)
        r.interruption?.let { Text("Ended early: $it", color = Color.Yellow, fontSize = 18.sp * textScale) }
        Text("${s.totalScore} points", color = Color.White, fontSize = 40.sp * textScale, fontWeight = FontWeight.Bold)
        val accuracy = s.accuracy?.let { String.format(Locale.US, " (%.0f%%)", it * PERCENT) }.orEmpty()
        Text("${s.hits} hits of ${s.scored} throws$accuracy", color = Color.White, fontSize = 18.sp * textScale)
        Text("Best streak ${s.bestStreak}, ${formatClock(r.durationSec)} long", color = Color.White, fontSize = 18.sp * textScale)
        Text(savedRound ?: "Saving the log...", color = Color.White, fontSize = 13.sp)
        Button(onClick = done, modifier = Modifier.heightIn(min = TOUCH_MIN)) { Text("Done") }
    }
}

@Composable
private fun RailButton(
    icon: ImageVector,
    description: String,
    selected: Boolean = false,
    size: Dp = TOUCH_MIN,
    onClick: () -> Unit,
) {
    FilledIconToggleButton(checked = selected, onCheckedChange = { onClick() }, modifier = Modifier.size(size)) {
        Icon(icon, contentDescription = description)
    }
}

/**
 * Start: a play triangle that almost fills the circle (the Material icon's fills only about half), with the Balls
 * setting in the middle in the button's color, so the ball count shows before every round. Still named "Start".
 */
@Composable
private fun StartButton(
    ballCount: Int,
    onClick: () -> Unit,
) {
    val colors = IconButtonDefaults.filledIconToggleButtonColors()
    FilledIconToggleButton(
        checked = false,
        onCheckedChange = { onClick() },
        colors = colors,
        modifier =
            Modifier.size(START_SIZE).semantics {
                contentDescription = "Start"
                stateDescription = "$ballCount balls"
            },
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                // An equilateral triangle pointing right, its corners on a circle PLAY_RADIUS_FRAC of the button's
                // radius around the center; the centroid is the center, so the number sits in its widest part.
                val r = size.minDimension / 2 * PLAY_RADIUS_FRAC
                val cx = size.width / 2
                val cy = size.height / 2
                val path =
                    Path().apply {
                        moveTo(cx + r, cy)
                        lineTo(cx - r / 2, cy - r * SQRT3_HALF)
                        lineTo(cx - r / 2, cy + r * SQRT3_HALF)
                        close()
                    }
                drawPath(path, colors.contentColor)
                drawPath(path, colors.contentColor, style = Stroke(width = r * PLAY_CORNER_FRAC, join = StrokeJoin.Round))
            }
            Text(
                ballCount.toString(),
                color = colors.containerColor,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clearAndSetSemantics {}, // the button says it
            )
        }
    }
}

/** The status message, bottom center, clear of the rail. */
@Composable
private fun Message(
    text: String,
    textScale: Float,
    modifier: Modifier,
) {
    Text(
        text,
        color = Color.Yellow,
        fontSize = 14.sp * textScale,
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite }.background(Color(0x99000000)).padding(6.dp),
    )
}

/** The camera's and detector's numbers and warnings; [inRound], the slow warning is an icon that reads from afar. */
@Composable
internal fun Hud(
    hud: HudState,
    game: ControlsView?,
    details: Boolean,
    inRound: Boolean,
    textScale: Float,
    modifier: Modifier,
) {
    // The warnings always show; the numbers only when the tracker details are switched on.
    val slowIcon = inRound && hud.warning != null
    val warning = hud.warning.takeUnless { slowIcon }
    val error = hud.error
    if (!details && !slowIcon && warning == null && error == null) return
    Column(modifier.background(Color(0x99000000)).padding(6.dp)) {
        if (slowIcon) SlowIcon(SLOW_ICON_SIZE * textScale)
        val style = FontFamily.Monospace
        if (!details) {
            warning?.let { Text(it, color = Color.Yellow, fontSize = 13.sp) }
            error?.let { Text("error: $it", color = Color.Red, fontSize = 13.sp) }
            return@Column
        }
        Text("camera ${hud.camera}", color = Color.White, fontFamily = style, fontSize = 11.sp)
        Text(String.format(Locale.US, "capture %.1f fps", hud.captureFps), color = Color.White, fontFamily = style, fontSize = 11.sp)
        Text(
            String.format(Locale.US, "detect %.1f/s %s", hud.detectionsPerSec, hud.cadence),
            color = Color.White,
            fontFamily = style,
            fontSize = 11.sp,
        )
        Text("ms ${hud.detectMs}", color = Color.White, fontFamily = style, fontSize = 11.sp)
        Text("boxes ${hud.boxes}  thermal ${hud.thermal}", color = Color.White, fontFamily = style, fontSize = 11.sp)
        Text(hud.temperature, color = Color.White, fontFamily = style, fontSize = 11.sp)
        Text("exposure ${hud.exposure}", color = Color.White, fontFamily = style, fontSize = 11.sp)
        warning?.let { Text(it, color = Color.Yellow, fontSize = 11.sp) }
        game?.let { g ->
            Text(
                "score ${g.summary.totalScore}  hits ${g.summary.hits}/${g.summary.scored}  streak ${g.summary.streak}",
                color = Color.White,
                fontFamily = style,
                fontSize = 11.sp,
            )
        }
        hud.error?.let { Text("error: $it", color = Color.Red, fontSize = 11.sp) }
        Text(ballColorNames.joinToString(" "), color = Color.Gray, fontFamily = style, fontSize = 9.sp)
    }
}

internal val TOUCH_MIN = 48.dp
private val START_SIZE = 72.dp

/** The play triangle's corners, as a share of the Start button's radius; the rounded corners reach a bit past them. */
private const val PLAY_RADIUS_FRAC = 0.78f

/** The play triangle's corner rounding (a stroke width), as a share of its corner radius. */
private const val PLAY_CORNER_FRAC = 0.18f
private const val SQRT3_HALF = 0.8660254f
private const val LONG_PRESS_MS = 800L
private const val TAP_MS = 250L
private const val DOUBLE_TAP_MS = 350L
private const val NS_PER_MS = 1_000_000L
internal val GAP = 8.dp
private val RAIL_MARGIN = 12.dp

/** The tempo stepper's step, in BPM. */
private const val BPM_STEP = 5.0

/** Start and the five other buttons in one column; a screen too short for it gets two columns. */
private val RAIL_COLUMN_HEIGHT = START_SIZE + (TOUCH_MIN + GAP) * 5
private val SIDE_PANEL_WIDTH = 300.dp
internal val ROW_MIN = 56.dp

/** The settings sheet: round length, ball count, auto-correct, trails, mirror, text size, haptics and the tracker details. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSheet(
    pipeline: LivePipeline,
    g: ControlsView,
    resetApp: () -> Unit,
    openHistory: () -> Unit,
    close: () -> Unit,
) {
    val game = pipeline.game
    val o = g.options
    val idle = g.round.phase == RoundPhase.IDLE
    var confirmReset by remember { mutableStateOf(false) }
    if (confirmReset) ConfirmReset(resetApp) { confirmReset = false }
    ModalBottomSheet(onDismissRequest = close) {
        Column(
            Modifier.padding(horizontal = 24.dp).sheetScroll(),
            verticalArrangement = Arrangement.spacedBy(GAP),
        ) {
            Stepper("Round length", drillLabel(g.round.drillSec), idle, { game.stepDrill(-1) }, { game.stepDrill(1) })
            val i = BALL_COUNTS.indexOf(o.ballCount)
            Stepper(
                "Balls",
                o.ballCount.toString(),
                idle,
                { BALL_COUNTS.getOrNull(i - 1)?.let { game.changeOptions { c -> c.copy(ballCount = it) } } },
                { BALL_COUNTS.getOrNull(i + 1)?.let { game.changeOptions { c -> c.copy(ballCount = it) } } },
            )
            ModeRow(o.roundMode, idle) { game.setRoundMode(it) }
            if (o.roundMode == RoundMode.BEAT) {
                val bpm = o.bpm.toInt()
                Stepper(
                    "Tempo",
                    "$bpm BPM",
                    true,
                    { game.setBpm(o.bpm - BPM_STEP) },
                    { game.setBpm(o.bpm + BPM_STEP) },
                )
                OutlinedButton(
                    onClick = { game.matchThrows() },
                    enabled = idle,
                    modifier = Modifier.fillMaxWidth().heightIn(min = ROW_MIN),
                ) { Text("Match my throws") }
                SwitchRow("Pulse with the beat", o.metronomePulse) { game.changeOptions { c -> c.copy(metronomePulse = it) } }
                SwitchRow("Ripple on a hit on tempo", o.metronomeRipple) { game.changeOptions { c -> c.copy(metronomeRipple = it) } }
                SwitchRow("Tail on the ticks on tempo", o.metronomeTail) { game.changeOptions { c -> c.copy(metronomeTail = it) } }
            }
            PatternRow(o.pattern, idle) { game.setPattern(it) }
            val sizes = TextSize.entries
            val t = sizes.indexOf(o.prefs.textSize)
            Stepper(
                "Text size",
                o.prefs.textSize.label,
                true,
                { sizes.getOrNull(t - 1)?.let { game.changeOptions { c -> c.copy(prefs = c.prefs.copy(textSize = it)) } } },
                { sizes.getOrNull(t + 1)?.let { game.changeOptions { c -> c.copy(prefs = c.prefs.copy(textSize = it)) } } },
            )
            val counts = COUNTDOWN_CHOICES_S
            val c = counts.indexOf(o.prefs.countdownSec)
            Stepper(
                "Countdown",
                "${o.prefs.countdownSec} s",
                idle,
                { counts.getOrNull(c - 1)?.let { game.changeOptions { c -> c.copy(prefs = c.prefs.copy(countdownSec = it)) } } },
                { counts.getOrNull(c + 1)?.let { game.changeOptions { c -> c.copy(prefs = c.prefs.copy(countdownSec = it)) } } },
            )
            SwitchRow("Spoken cues", o.prefs.spoken) { game.changeOptions { c -> c.copy(prefs = c.prefs.copy(spoken = it)) } }
            SwitchRow("Double tap starts a round", o.prefs.doubleTapStart) {
                game.changeOptions { c -> c.copy(prefs = c.prefs.copy(doubleTapStart = it)) }
            }
            SwitchRow("Auto-correct targets", o.autoCorrect) { game.changeOptions { c -> c.copy(autoCorrect = it) } }
            SwitchRow("Arcade popups and sounds", o.arcadePopups) { game.changeOptions { c -> c.copy(arcadePopups = it) } }
            SwitchRow("Sound on a miss", o.missSound) { game.changeOptions { c -> c.copy(missSound = it) } }
            TrailRow(o.trailStyle) { game.changeOptions { c -> c.copy(trailStyle = it) } }
            SwitchRow("Mirror the picture", o.mirror) { game.changeOptions { c -> c.copy(mirror = it) } }
            SwitchRow("Buzz on hit and miss", o.prefs.haptics) { game.changeOptions { c -> c.copy(prefs = c.prefs.copy(haptics = it)) } }
            // Hidden: holding the title shows the heat-test settings. They stay shown while one is not at its default.
            var heatTest by remember { mutableStateOf(false) }
            Text(
                "Advanced",
                style = MaterialTheme.typography.titleMedium,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .pointerInput(Unit) { detectTapGestures(onLongPress = { heatTest = true }) }
                        .padding(vertical = GAP),
            )
            if (heatTest || o.prefs.heatTest) HeatTestRows(game, o.prefs, idle)
            SwitchRow("Tracker details", o.hudVisible) { game.changeOptions { c -> c.copy(hudVisible = it) } }
            BeepDelayRow(o.prefs.beepDelayMs) { ms -> game.changeOptions { c -> c.copy(prefs = c.prefs.copy(beepDelayMs = ms)) } }
            Stepper(
                "Shutter",
                shutterText(o.prefs.shutter),
                idle,
                { shutterStep(o.prefs.shutter, -1)?.let { s -> game.changeOptions { c -> c.copy(prefs = c.prefs.copy(shutter = s)) } } },
                { shutterStep(o.prefs.shutter, 1)?.let { s -> game.changeOptions { c -> c.copy(prefs = c.prefs.copy(shutter = s)) } } },
            )
            Text(
                "A faster shutter blurs the balls less; the picture gets grainier, not darker (up to the camera's limit). " +
                    "Its brightness is set from the light when you pick it.",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // For development: the camera restarts so its session has the recorder (or not).
            SwitchRow("Record the camera in rounds", o.prefs.recordCamera, enabled = idle) {
                game.changeOptions { c -> c.copy(prefs = c.prefs.copy(recordCamera = it)) }
                pipeline.restartCamera()
            }
            if (o.prefs.recordCamera) {
                Text(
                    "Each round's video is saved on this phone next to its log (rounds folder), about 120 MB a minute.",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(
                onClick = {
                    close()
                    openHistory()
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = ROW_MIN),
            ) { Text("Round history") }
            OutlinedButton(
                onClick = { confirmReset = true },
                enabled = idle,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.fillMaxWidth().heightIn(min = ROW_MIN),
            ) { Text("Reset app") }
            Button(onClick = close, modifier = Modifier.fillMaxWidth().heightIn(min = ROW_MIN)) { Text("Close") }
            Box(Modifier.size(GAP))
        }
    }
}

/** Hidden settings to compare how warm the phone gets; the app's log and the round logs say which were in use. */
@Composable
private fun HeatTestRows(
    game: LiveGame,
    prefs: AppPrefs,
    idle: Boolean,
) {
    fun cap(perSec: Int) = if (perSec == 0) "No cap" else "$perSec/s"

    @Composable
    fun row(
        label: String,
        value: String,
        choices: List<Int>,
        now: Int,
        change: (AppPrefs, Int) -> AppPrefs,
    ) {
        fun step(by: Int) {
            val next = choices.getOrNull(choices.indexOf(now) + by) ?: return
            game.changeOptions { c -> c.copy(prefs = change(c.prefs, next)) }
        }
        Stepper(label, value, idle, { step(-1) }, { step(1) })
    }
    row("Preview", cap(prefs.previewPerSec), PREVIEW_CHOICES_PER_SEC, prefs.previewPerSec, { p, n -> p.copy(previewPerSec = n) })
    row("Detections", cap(prefs.detectPerSec), DETECT_CHOICES_PER_SEC, prefs.detectPerSec, { p, n -> p.copy(detectPerSec = n) })
    // The camera starts again with a new detector (LivePipeline sees the change).
    row(
        "Detector threads",
        prefs.detectThreads.toString(),
        THREAD_CHOICES,
        prefs.detectThreads,
        { p, n -> p.copy(detectThreads = n) },
    )
}

@Composable
private fun ConfirmReset(
    reset: () -> Unit,
    cancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = cancel,
        title = { Text("Reset the app?") },
        text = { Text("Your targets and settings are cleared and the tutorial starts again. Saved round logs are kept.") },
        confirmButton = {
            TextButton(onClick = reset, modifier = Modifier.heightIn(min = TOUCH_MIN)) {
                Text("Reset", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = cancel, modifier = Modifier.heightIn(min = TOUCH_MIN)) { Text("Cancel") } },
    )
}

@Composable
private fun Stepper(
    label: String,
    value: String,
    enabled: Boolean,
    less: () -> Unit,
    more: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().heightIn(min = ROW_MIN), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 18.sp)
        FilledIconButton(onClick = less, enabled = enabled, modifier = Modifier.size(ROW_MIN)) {
            Text("\u2212", fontSize = 24.sp, modifier = Modifier.semantics { contentDescription = "$label: less" })
        }
        Text(value, Modifier.width(96.dp), fontSize = 18.sp, textAlign = TextAlign.Center)
        FilledIconButton(onClick = more, enabled = enabled, modifier = Modifier.size(ROW_MIN)) {
            Icon(Icons.Default.Add, contentDescription = "$label: more")
        }
    }
}

/** Basic, Beat or Sniper. */
@Composable
private fun ModeRow(
    mode: RoundMode,
    enabled: Boolean,
    pick: (RoundMode) -> Unit,
) {
    Row(Modifier.fillMaxWidth().heightIn(min = ROW_MIN), verticalAlignment = Alignment.CenterVertically) {
        Text("Mode", Modifier.weight(1f), fontSize = 18.sp)
        for (m in RoundMode.entries) {
            FilterChip(
                selected = mode == m,
                onClick = { pick(m) },
                enabled = enabled,
                label = { Text(m.code.replaceFirstChar { it.uppercase() }, fontSize = 16.sp) },
                modifier = Modifier.padding(start = GAP).heightIn(min = TOUCH_MIN),
            )
        }
    }
}

/** The look of the trails behind the balls, the web's Trails menu without its numbers. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TrailRow(
    style: TrailStyle,
    pick: (TrailStyle) -> Unit,
) {
    FlowRow(Modifier.fillMaxWidth(), itemVerticalAlignment = Alignment.CenterVertically) {
        Text("Trails behind the balls", Modifier.padding(end = GAP), fontSize = 18.sp)
        for (s in TrailStyle.entries) {
            FilterChip(
                selected = style == s,
                onClick = { pick(s) },
                label = { Text(s.label.substringAfter("\u00b7 "), fontSize = 16.sp) },
                modifier = Modifier.padding(end = GAP).heightIn(min = TOUCH_MIN),
            )
        }
    }
}

/** The pattern saved with the rounds. A siteswap sets Balls once the field is left or Done is pressed. */
@Composable
private fun PatternRow(
    pattern: String,
    enabled: Boolean,
    commit: (String) -> Unit,
) {
    var text by remember(pattern) { mutableStateOf(pattern) }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it.take(MAX_PATTERN_LENGTH) },
        enabled = enabled,
        label = { Text("Pattern (such as 531 or a name)") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { commit(text) }),
        modifier = Modifier.fillMaxWidth().onFocusChanged { if (!it.isFocused && text != pattern) commit(text) },
    )
}

/**
 * Advanced: how long after the apex the hit and miss sounds and buzzes come. A peak found late (from the detector's
 * boxes, about 0.13 s) comes at about the same time as one found at once. Saved when the thumb is let go.
 */
@Composable
private fun BeepDelayRow(
    delayMs: Int,
    commit: (Int) -> Unit,
) {
    var value by remember(delayMs) { mutableFloatStateOf(delayMs.toFloat()) }
    val shown = value.roundToInt()
    Column(Modifier.fillMaxWidth().heightIn(min = ROW_MIN)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Beep delay", Modifier.weight(1f), fontSize = 18.sp)
            Text(if (shown == 0) "Off" else "$shown ms", fontSize = 18.sp)
        }
        Slider(
            value = value,
            onValueChange = { value = it },
            onValueChangeFinished = { commit(value.roundToInt()) },
            valueRange = 0f..MAX_BEEP_DELAY_MS.toFloat(),
            steps = MAX_BEEP_DELAY_MS / BEEP_DELAY_STEP_MS - 1,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Beep delay" },
        )
        Text(
            "Sounds and buzzes come this long after the top of a throw, so they keep a steady time. " +
                "About 150 ms covers most late peaks.",
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun SwitchRow(
    label: String,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    // The whole row toggles (a bigger target, and one TalkBack item that reads the label and the state).
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = ROW_MIN)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), fontSize = 18.sp)
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}
