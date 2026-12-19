package dev.jtrack.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.jtrack.app.pipeline.EditMode
import dev.jtrack.app.pipeline.GameView
import dev.jtrack.app.pipeline.HudState
import dev.jtrack.app.pipeline.LiveGame
import dev.jtrack.app.pipeline.LivePipeline
import dev.jtrack.core.detect.ballColorNames
import dev.jtrack.core.game.FLASH_SEC
import dev.jtrack.core.game.MISS_MARKER_SEC
import dev.jtrack.core.game.POPUP_SEC
import dev.jtrack.core.game.RoundPhase
import dev.jtrack.core.game.StatsSummary
import dev.jtrack.core.game.drillLabel
import dev.jtrack.core.game.fadeAlpha
import dev.jtrack.core.game.formatClock
import dev.jtrack.core.track.TrackStatus
import java.util.Locale

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGame(
    g: GameView,
    mirrored: Boolean,
    scale: Float,
    left: Float,
    top: Float,
    drawW: Float,
) {
    fun mx(x: Double): Float = if (mirrored) left + drawW - (x * scale).toFloat() else left + (x * scale).toFloat()

    fun my(y: Double): Float = top + (y * scale).toFloat()
    g.targets?.let { t ->
        for (c in listOf(t.left, t.right)) {
            drawCircle(Color(0xFF00E0A0), (c.radiusPx * scale).toFloat(), Offset(mx(c.xPx), my(c.yPx)), style = Stroke(width = 3f))
        }
    }
    for (m in g.marks) {
        drawCircle(Color.White.copy(alpha = m.alpha.toFloat()), 7f, Offset(mx(m.xPx), my(m.yPx)))
    }
    for (tr in g.tracks) {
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
            // The whole circle flashes (green for a hit, red for a miss) with a white outline, as on the web.
            val fill = if (e.hit) Color(0xFF66FF66) else Color(0xFFFF3030)
            drawCircle(fill.copy(alpha = flash * FLASH_FILL_ALPHA), radius, center)
            drawCircle(Color.White.copy(alpha = flash), radius, center, style = Stroke(width = 4f))
        }
        val dot = fadeAlpha(a.ageSec, MISS_MARKER_SEC).toFloat()
        if (dot > 0f) {
            val peak = Offset(mx(e.peakXPx), my(e.peakYPx))
            drawCircle(Color.White.copy(alpha = dot), 8f, peak)
            drawCircle(Color.Black.copy(alpha = dot), 8f, peak, style = Stroke(width = 2f))
        }
        val popup = fadeAlpha(a.ageSec, POPUP_SEC).toFloat()
        if (e.hit && popup > 0f) {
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

/** The live camera picture (mirrored like a selfie, display only), the detector's boxes and the HUD. */
@Composable
fun LiveScreen(
    pipeline: LivePipeline,
    permissionDenied: Boolean,
) {
    val view by pipeline.view.collectAsState()
    val hud by pipeline.hud.collectAsState()
    val latest = rememberUpdatedState(view)
    val savedRound by pipeline.savedRound.collectAsState()
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val v = view
        if (v != null) {
            Canvas(
                Modifier.fillMaxSize().pointerInput(Unit) {
                    val tolPx = 24.dp.toPx()

                    fun toVideo(p: Offset): Pair<Double, Double>? {
                        val cur = latest.value ?: return null
                        val scale = minOf(size.width.toFloat() / cur.uprightWidthPx, size.height.toFloat() / cur.uprightHeightPx)
                        val drawW = cur.uprightWidthPx * scale
                        val left = (size.width - drawW) / 2
                        val top = (size.height - cur.uprightHeightPx * scale) / 2
                        val x = if (cur.mirrored) left + drawW - p.x else p.x - left
                        return Pair((x / scale).toDouble(), ((p.y - top) / scale).toDouble())
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val cur = latest.value
                        val v2 = toVideo(down.position)
                        if (cur != null && v2 != null) {
                            val scale = minOf(size.width.toFloat() / cur.uprightWidthPx, size.height.toFloat() / cur.uprightHeightPx)
                            pipeline.game.pointerDown(v2.first, v2.second, (tolPx / scale).toDouble())
                        }
                        var startSpreadPx = 0f
                        var pinching = false
                        var twoDown = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) {
                                if (pinching) pipeline.game.pinchEnd() else pipeline.game.pointerUp()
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
                if (g != null) drawGame(g, v.mirrored, scale, left, top, drawW)
                for (d in v.detections) {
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
        Hud(hud, view?.game, permissionDenied, Modifier.padding(8.dp))
        view?.game?.let {
            Controls(pipeline.game, it, Modifier.align(Alignment.CenterEnd).padding(12.dp))
            RoundOverlay(pipeline.game, it, savedRound, Modifier.fillMaxSize())
            it.message?.let { m -> Message(m, Modifier.align(Alignment.BottomCenter).padding(12.dp)) }
        }
    }
}

/**
 * The controls as an icon rail on the right edge. Idle: start, the round length, practice, suggest targets, edit
 * targets, reset. During a round only Stop.
 */
@Composable
private fun Controls(
    game: LiveGame,
    g: GameView,
    modifier: Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        when (g.round.phase) {
            RoundPhase.STARTING, RoundPhase.RUNNING -> RailButton(Icons.Default.Close, "Stop") { game.stopRound() }
            RoundPhase.ENDING, RoundPhase.OVER -> Unit
            RoundPhase.IDLE -> {
                RailButton(Icons.Default.PlayArrow, "Start") { game.startRound() }
                RailChip(drillChip(g.round.drillSec), "Round length: ${drillLabel(g.round.drillSec)}. Tap to change.") {
                    game.cycleDrill()
                }
                RailButton(Icons.Default.Place, "Practice", selected = g.practice) { game.setPractice(!g.practice) }
                RailButton(Icons.Default.Star, "Suggest targets", enabled = g.practice) { game.suggestTargets() }
                val editing = g.editMode != EditMode.OFF
                RailButton(Icons.Default.Edit, "Edit targets", selected = editing) {
                    game.setEditMode(if (editing) EditMode.OFF else EditMode.TARGETS)
                }
                RailButton(Icons.Default.Refresh, "Reset targets") { game.resetTargets() }
            }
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
        modifier = Modifier.size(48.dp).semantics { contentDescription = description },
    ) {
        Text(text, fontSize = 13.sp)
    }
}

/** The Start countdown's number, the round clock and score, and the summary of a finished round. */
@Composable
private fun RoundOverlay(
    game: LiveGame,
    g: GameView,
    savedRound: String?,
    modifier: Modifier,
) {
    val r = g.round
    Box(modifier) {
        when (r.phase) {
            RoundPhase.STARTING ->
                Text(
                    r.startSecondsLeft.toString(),
                    color = Color.White,
                    fontSize = 160.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.Center),
                )
            RoundPhase.RUNNING, RoundPhase.ENDING ->
                Column(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 12.dp, end = 84.dp)
                        .background(Color(0x99000000))
                        .padding(8.dp),
                    horizontalAlignment = Alignment.End,
                ) {
                    val clock = formatClock(r.clockSec.toDouble())
                    Text(if (r.timed) clock else "$clock \u2191", color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Bold)
                    Text("${g.summary.totalScore} pts", color = Color.White, fontSize = 24.sp)
                    Text("${g.summary.hits}/${g.summary.scored} hits", color = Color.White, fontSize = 16.sp)
                }
            RoundPhase.OVER -> r.over?.let { RoundSummary(game, it, r.durationSec, savedRound, Modifier.align(Alignment.Center)) }
            RoundPhase.IDLE -> Unit
        }
    }
}

@Composable
private fun RoundSummary(
    game: LiveGame,
    s: StatsSummary,
    durationSec: Double,
    savedRound: String?,
    modifier: Modifier,
) {
    Column(
        modifier.background(Color(0xDD000000)).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("Round over", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text("${s.totalScore} points", color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Bold)
        val accuracy = s.accuracy?.let { String.format(Locale.US, " (%.0f%%)", it * PERCENT) }.orEmpty()
        Text("${s.hits} hits of ${s.scored} throws$accuracy", color = Color.White, fontSize = 18.sp)
        Text("Best streak ${s.bestStreak}, ${formatClock(durationSec)} long", color = Color.White, fontSize = 18.sp)
        Text(savedRound ?: "Saving the log...", color = Color.LightGray, fontSize = 13.sp)
        Button(onClick = { game.dismissRound() }) { Text("Done") }
    }
}

@Composable
private fun RailButton(
    icon: ImageVector,
    description: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    FilledIconToggleButton(checked = selected, onCheckedChange = { onClick() }, enabled = enabled, modifier = Modifier.size(48.dp)) {
        Icon(icon, contentDescription = description)
    }
}

/** The status message, bottom center, clear of the rail. */
@Composable
private fun Message(
    text: String,
    modifier: Modifier,
) {
    Text(text, color = Color.Yellow, fontSize = 14.sp, modifier = modifier.background(Color(0x99000000)).padding(6.dp))
}

@Composable
private fun Hud(
    hud: HudState,
    game: GameView?,
    permissionDenied: Boolean,
    modifier: Modifier,
) {
    Column(modifier.background(Color(0x99000000)).padding(6.dp)) {
        val style = FontFamily.Monospace
        if (permissionDenied) Text("The camera permission is needed to track the balls.", color = Color.Yellow, fontSize = 13.sp)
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
        hud.warning?.let { Text(it, color = Color.Yellow, fontSize = 11.sp) }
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
