package dev.jtrack.app.labeler

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** The stage beside a scrolling control panel in landscape (the Fold's screens open), above it in portrait. */
@Composable
fun LabelerLayout(
    stage: @Composable BoxScope.() -> Unit,
    panel: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val portraitPanelMax = maxHeight * PORTRAIT_PANEL_SHARE
        val panelBox: @Composable (Modifier) -> Unit = { m ->
            Column(m.verticalScroll(rememberScrollState()).padding(8.dp)) { panel() }
        }
        if (maxWidth > maxHeight) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxHeight(), content = stage)
                panelBox(Modifier.width(PANEL_WIDTH).fillMaxHeight())
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth(), content = stage)
                panelBox(Modifier.fillMaxWidth().heightIn(max = portraitPanelMax))
            }
        }
    }
}

/** A row of equally wide buttons. */
@Composable
fun StepRow(buttons: List<Pair<String, () -> Unit>>) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        buttons.forEach { (label, action) ->
            OutlinedButton(onClick = action, contentPadding = TIGHT, modifier = Modifier.weight(1f)) {
                Text(label, maxLines = 1, overflow = TextOverflow.Clip)
            }
        }
    }
}

/** Seeks to a frame when the thumb is let go (decoding on every move would lag behind the finger). */
@Composable
fun FrameSlider(
    index: Int,
    count: Int,
    onSeek: (Int) -> Unit,
) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    Slider(
        value = dragging ?: index.toFloat(),
        onValueChange = { dragging = it },
        onValueChangeFinished = {
            dragging?.let { onSeek(it.toInt()) }
            dragging = null
        },
        valueRange = 0f..maxOf(1, count - 1).toFloat(),
    )
}

private val PANEL_WIDTH = 248.dp
private const val PORTRAIT_PANEL_SHARE = 0.45f
