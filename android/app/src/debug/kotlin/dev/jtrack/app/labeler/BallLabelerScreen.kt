package dev.jtrack.app.labeler

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.jtrack.core.detect.ballColorNames
import dev.jtrack.core.labeler.LabelBox
import dev.jtrack.core.util.jsToFixed

/** Box and chip color per ball, as the web labeler's `ballColors.ts`. */
fun ballColor(ball: String): Color =
    when (ball) {
        "red" -> Color(0xFFFF4D4D)
        "green" -> Color(0xFF4DFF6A)
        "blue" -> Color(0xFF4DA3FF)
        "unknown" -> Color(0xFF9AA0A6)
        "purple" -> Color(0xFFC07DFF)
        "white" -> Color(0xFFFFFFFF)
        "lightblue" -> Color(0xFF5EF2FF)
        else -> Color.White
    }

/** How close to a box edge (dp) a finger grabs it: bigger than a mouse's 4-6 px, since a fingertip hides the edge. */
private const val GRAB_DP = 14f

@Composable
fun BallLabelerScreen(
    labeler: BallLabeler,
    onClose: () -> Unit,
) {
    val view = remember(labeler) { StageView() }
    val density = LocalDensity.current.density
    val gestures =
        remember(labeler, view) {
            object : StageGestures {
                override fun onPress(video: Offset) = labeler.press(video, (GRAB_DP * density / view.scale).toDouble())

                override fun onMove(video: Offset) = labeler.move(video)

                override fun onRelease(
                    video: Offset,
                    moved: Boolean,
                    heldMs: Long,
                ) = labeler.release(video, moved)

                override fun onCancel() = labeler.cancelGesture()
            }
        }
    val hasFrame = labeler.bitmap != null
    LaunchedEffect(labeler, hasFrame) { if (hasFrame) view.fit(labeler.frames.uprightWidthPx, labeler.frames.uprightHeightPx) }
    LabelerLayout(
        stage = {
            VideoStage(labeler.bitmap, view, gestures) {
                val suggested = labeler.status == FrameStatus.SUGGESTED || labeler.status == FrameStatus.NONE
                labeler.boxes.forEachIndexed { i, box -> drawBox(view, box, i == labeler.selected, suggested, density) }
                labeler.drawing?.let { drawBox(view, it, selected = true, dashed = true, density = density) }
            }
            StageCaption(
                "${frameText(labeler.tSec(), labeler.index, labeler.frameCount)} · ${labeler.status.text} · " +
                    "${labeler.boxes.size} box${if (labeler.boxes.size == 1) "" else "es"}",
            )
        },
        panel = { BallPanel(labeler, view, onClose) },
    )
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawBox(
    view: StageView,
    box: LabelBox,
    selected: Boolean,
    dashed: Boolean,
    density: Float,
) {
    val a = view.toScreen(box.x1, box.y1)
    val b = view.toScreen(box.x2, box.y2)
    val color = ballColor(box.ball)
    val dash = if (dashed) PathEffect.dashPathEffect(floatArrayOf(6 * density, 4 * density)) else null
    drawRect(color, a, Size(b.x - a.x, b.y - a.y), style = Stroke(width = (if (selected) 3f else 1.5f) * density, pathEffect = dash))
    if (selected) {
        for (corner in listOf(a, b, Offset(a.x, b.y), Offset(b.x, a.y))) {
            drawCircle(Color.Black, 6 * density, corner)
            drawCircle(color, 4.5f * density, corner)
        }
    }
}

fun frameText(
    tSec: Double,
    index: Int,
    count: Int,
) = "${jsToFixed(tSec, 3)} s · frame ${index + 1} / $count"

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BallPanel(
    labeler: BallLabeler,
    view: StageView,
    onClose: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(labeler.clip, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f), maxLines = 2)
            OutlinedButton(onClick = onClose, contentPadding = TIGHT) { Text("Close") }
        }
        StepRow(
            listOf(
                "−${labeler.stride}" to { labeler.step(-labeler.stride) },
                "−1" to { labeler.step(-1) },
                "+1" to { labeler.step(1) },
                "+${labeler.stride}" to { labeler.step(labeler.stride) },
            ),
        )
        FrameSlider(labeler.index, labeler.frameCount) { labeler.go(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = labeler::cycleStride, contentPadding = TIGHT, modifier = Modifier.weight(1f)) {
                Text("Stride ${labeler.stride}")
            }
            OutlinedButton(onClick = view::refit, contentPadding = TIGHT, modifier = Modifier.weight(1f)) { Text("Fit") }
        }
        if (labeler.status == FrameStatus.ACCEPTED) {
            OutlinedButton(onClick = labeler::unaccept, enabled = !labeler.busy, modifier = Modifier.fillMaxWidth()) {
                Text("Un-accept")
            }
        } else {
            Button(
                onClick = labeler::accept,
                enabled = !labeler.busy,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32), contentColor = Color.White),
            ) { Text("Accept, then +${labeler.stride}") }
        }
        val current = labeler.selected?.let { labeler.boxes.getOrNull(it)?.ball } ?: labeler.pendingBall
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ballColorNames.forEach { ball -> BallChip(ball, ball == current) { labeler.setBall(ball) } }
        }
        Text(
            if (labeler.selected !=
                null
            ) {
                "Tap a color to change the selected box"
            } else {
                "Color for the next new box: ${labeler.pendingBall ?: "automatic"}"
            },
            style = MaterialTheme.typography.bodySmall,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(
                onClick = labeler::deleteSelected,
                enabled = labeler.selected != null,
                contentPadding = TIGHT,
                modifier = Modifier.weight(1f),
            ) {
                Text("Delete box")
            }
            OutlinedButton(
                onClick = labeler::selectNext,
                enabled = labeler.boxes.isNotEmpty(),
                contentPadding = TIGHT,
                modifier = Modifier.weight(1f),
            ) {
                Text("Next box")
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { labeler.suggestFromModel(true) }, contentPadding = TIGHT) { Text("Model") }
            Switch(checked = labeler.suggest, onCheckedChange = { labeler.toggleSuggest() })
            Text("Suggest", style = MaterialTheme.typography.bodySmall)
        }
        StepRow(listOf("◀ accepted" to { labeler.jumpToAccepted(-1) }, "accepted ▶" to { labeler.jumpToAccepted(1) }))
        Text("${labeler.labels.frames.size} frames accepted · ${labeler.saveStatus}", style = MaterialTheme.typography.bodySmall)
        Text(labeler.modelStatus, style = MaterialTheme.typography.bodySmall)
        Text(BALL_HELP, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun BallChip(
    ball: String,
    chosen: Boolean,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        contentPadding = TIGHT,
        modifier = if (chosen) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.extraLarge) else Modifier,
    ) {
        Box(Modifier.size(12.dp).background(ballColor(ball), CircleShape))
        Text(" $ball", style = MaterialTheme.typography.labelMedium)
    }
}

private const val BALL_HELP =
    "Drag on the picture to draw a box; tap an empty spot for a ball-sized box (the first tap only deselects). " +
        "Drag a box to move it, or its edges and corners to resize. Two fingers zoom and pan. Box every ball you can " +
        "see, tight to its glow, including in a hand or partly hidden; a frame with no ball can be accepted empty. " +
        "Dashed boxes are suggestions (earlier frames and the model) and are saved only when you accept. A plain " +
        "(unlit) ball takes its own color, an unlit LED ball unknown."

/** Unused padding inside buttons, so four fit across the panel. */
val TIGHT =
    androidx.compose.foundation.layout
        .PaddingValues(horizontal = 8.dp, vertical = 4.dp)

@Composable
fun StageCaption(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = Color.White,
        modifier = Modifier.background(Color(0x99000000)).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}
