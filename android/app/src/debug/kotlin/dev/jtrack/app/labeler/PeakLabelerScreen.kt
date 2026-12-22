package dev.jtrack.app.labeler

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.jtrack.core.labeler.peaksNear
import dev.jtrack.core.labeler.peaksSummary
import dev.jtrack.core.labeler.sameFrame
import kotlin.math.abs
import kotlin.math.roundToInt

private val markColor = Color(0xFFFFD54F)

@Composable
fun PeakLabelerScreen(
    labeler: PeakLabeler,
    onClose: () -> Unit,
) {
    val view = remember(labeler) { StageView() }
    val density = LocalDensity.current.density
    val gestures =
        remember(labeler) {
            object : StageGestures {
                override fun onPress(video: Offset) = labeler.press(video)

                override fun onMove(video: Offset) = labeler.move(video)

                override fun onRelease(
                    video: Offset,
                    moved: Boolean,
                    heldMs: Long,
                ) = labeler.release(video, moved, heldMs)

                override fun onCancel() = labeler.cancelGesture()
            }
        }
    val hasFrame = labeler.bitmap != null
    LaunchedEffect(labeler, hasFrame) { if (hasFrame) view.fit(labeler.frames.uprightWidthPx, labeler.frames.uprightHeightPx) }
    LabelerLayout(
        stage = {
            VideoStage(labeler.bitmap, view, gestures) {
                val t = labeler.tSec()
                for (p in labeler.data.peaksNear(t, PeakLabeler.SHOW_WINDOW_SEC)) {
                    val c = view.toScreen(p.xPx, p.yPx)
                    if (sameFrame(p.tSec, t)) {
                        drawCircle(markColor, MARK_DP * density, c, style = Stroke(2.5f * density))
                        drawCircle(markColor, 2 * density, c)
                    } else {
                        val alpha = (1 - abs(p.tSec - t) / PeakLabeler.SHOW_WINDOW_SEC).toFloat() * NEIGHBOR_ALPHA
                        drawCircle(Color.White.copy(alpha = alpha), MARK_DP * density, c, style = Stroke(1.5f * density))
                    }
                }
                labeler.finger?.let { drawLoupe(labeler, view, it, density) }
            }
            StageCaption("${frameText(labeler.tSec(), labeler.index, labeler.frameCount)} · ${peaksSummary(labeler.data)}")
        },
        panel = { PeakPanel(labeler, view, onClose) },
    )
}

/**
 * The spot under the finger, magnified in a circle at the top of the stage on the other side from the finger (the
 * fingertip hides the ball), with a cross where the mark will go.
 */
private fun DrawScope.drawLoupe(
    labeler: PeakLabeler,
    view: StageView,
    finger: Offset,
    density: Float,
) {
    val bmp = labeler.bitmap ?: return
    val image = bmp.asImageBitmap()
    val radius = LOUPE_DP * density
    val fingerOnScreen = view.toScreen(finger.x.toDouble(), finger.y.toDouble())
    val margin = 8 * density
    val center = Offset(if (fingerOnScreen.x > size.width / 2) margin + radius else size.width - margin - radius, margin + radius)
    // Video px shown across the loupe's radius
    val srcRadius = radius / (view.scale * LOUPE_ZOOM)
    val srcSide = (2 * srcRadius).roundToInt().coerceIn(2, minOf(bmp.width, bmp.height))
    val left = (finger.x - srcSide / 2f).roundToInt().coerceIn(0, bmp.width - srcSide)
    val top = (finger.y - srcSide / 2f).roundToInt().coerceIn(0, bmp.height - srcSide)
    val k = 2 * radius / srcSide // screen px per video px in the loupe
    val circle =
        Path().apply {
            addOval(
                androidx.compose.ui.geometry
                    .Rect(center, radius),
            )
        }
    clipPath(circle) {
        drawRect(
            Color.Black,
            center - Offset(radius, radius),
            androidx.compose.ui.geometry
                .Size(2 * radius, 2 * radius),
        )
        drawImage(
            image,
            srcOffset = IntOffset(left, top),
            srcSize = IntSize(srcSide, srcSide),
            dstOffset = IntOffset((center.x - radius).roundToInt(), (center.y - radius).roundToInt()),
            dstSize = IntSize((2 * radius).roundToInt(), (2 * radius).roundToInt()),
        )
        // Existing marks on this frame, in the loupe
        val t = labeler.tSec()
        for (p in labeler.data.peaks.filter { sameFrame(it.tSec, t) }) {
            val c = Offset(center.x - radius + (p.xPx.toFloat() - left) * k, center.y - radius + (p.yPx.toFloat() - top) * k)
            drawCircle(markColor, MARK_DP * density, c, style = Stroke(2 * density))
        }
    }
    drawCircle(Color.White, radius, center, style = Stroke(2 * density))
    val cross = Offset(center.x - radius + (finger.x - left) * k, center.y - radius + (finger.y - top) * k)
    val arm = 10 * density
    drawLine(Color.Red, cross - Offset(arm, 0f), cross + Offset(arm, 0f), 1.5f * density)
    drawLine(Color.Red, cross - Offset(0f, arm), cross + Offset(0f, arm), 1.5f * density)
    drawCircle(Color.Red, 3 * density, fingerOnScreen, style = Stroke(1.5f * density))
}

@Composable
private fun PeakPanel(
    labeler: PeakLabeler,
    view: StageView,
    onClose: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(labeler.clip, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f), maxLines = 2)
            OutlinedButton(onClick = onClose, contentPadding = TIGHT) { Text("Close") }
        }
        Button(onClick = labeler::togglePlay, modifier = Modifier.fillMaxWidth()) {
            Text(if (labeler.playing) "Pause" else "Play at ${speedText(labeler.speed)}")
        }
        StepRow(
            listOf(
                "−$FAST_STEP" to { labeler.step(-FAST_STEP) },
                "−1" to { labeler.step(-1) },
                "+1" to { labeler.step(1) },
                "+$FAST_STEP" to { labeler.step(FAST_STEP) },
            ),
        )
        FrameSlider(labeler.index, labeler.frameCount) { labeler.seek(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = labeler::cycleSpeed, contentPadding = TIGHT, modifier = Modifier.weight(1f)) {
                Text("Speed ${speedText(labeler.speed)}")
            }
            OutlinedButton(onClick = view::refit, contentPadding = TIGHT, modifier = Modifier.weight(1f)) { Text("Fit") }
        }
        OutlinedButton(onClick = labeler::undo, enabled = labeler.canUndo, modifier = Modifier.fillMaxWidth()) {
            Text("Undo last mark")
        }
        StepRow(listOf("◀ mark" to { labeler.jumpToMark(-1) }, "mark ▶" to { labeler.jumpToMark(1) }))
        Text("${peaksSummary(labeler.data)} · ${labeler.saveStatus}", style = MaterialTheme.typography.bodySmall)
        Text(PEAK_HELP, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun speedText(speed: Double) = "${if (speed == 1.0) "1" else speed.toString()}×"

private const val FAST_STEP = 5
private const val MARK_DP = 10f
private const val LOUPE_DP = 72f
private const val LOUPE_ZOOM = 4f
private const val NEIGHBOR_ALPHA = 0.6f

private const val PEAK_HELP =
    "An apex is where a thrown ball stops rising and starts falling. Play slowly, pause as a ball nears the top, " +
        "step to the frame where it is highest, then touch the ball: the loupe shows the spot, and the mark goes where " +
        "you lift your finger. Touching again near a mark on the same frame corrects it; press and hold a mark to " +
        "delete it. Two fingers zoom and pan. Mark every apex from the first throw of a stretch to its last: the " +
        "evaluation counts the app's peaks between your first and last mark, and any you did not mark as extra."
