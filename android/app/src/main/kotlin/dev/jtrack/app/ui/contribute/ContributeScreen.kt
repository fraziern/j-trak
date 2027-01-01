package dev.jtrack.app.ui.contribute

import android.media.AudioManager
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jtrack.app.contribute.ClipDetails
import dev.jtrack.app.contribute.Contributions
import dev.jtrack.app.contribute.PackState
import dev.jtrack.app.contribute.SUBMISSION_PAGE
import dev.jtrack.app.ui.SwitchRow
import dev.jtrack.core.contribute.BallKind
import dev.jtrack.core.contribute.CONSENT_TERMS
import dev.jtrack.core.contribute.Lighting
import dev.jtrack.core.contribute.MAX_NOTE_LENGTH
import dev.jtrack.core.contribute.MAX_SUBMISSION_BYTES
import dev.jtrack.core.contribute.RecordedRound
import dev.jtrack.core.contribute.submissionFileName
import dev.jtrack.core.contribute.submissionId
import kotlinx.coroutines.launch
import java.io.File
import java.security.SecureRandom
import java.util.Locale

private val TOUCH_MIN = 48.dp
private val PANEL = Color(0xFF101014)
private val CARD = Color(0xFF1C1C24)
private val MUTED = Color(0xFFB8B8C4)

/** More than the app plays with: a clip of a larger pattern helps too. */
private val CLIP_BALL_COUNTS = 3..7
private const val BYTES_PER_MB = 1_000_000.0
private const val VIDEO_ASPECT = 16f / 9f
private val STAMP = Regex("round-(\\d{4})(\\d{2})(\\d{2})-(\\d{2})(\\d{2})\\d{2}\\.mp4")

/** Such as "2026-12-26 14:05 · 96 MB", from the recording's name and size. */
internal fun roundLabel(
    videoName: String,
    sizeBytes: Long,
): String {
    val name = STAMP.matchEntire(videoName)?.destructured?.let { (y, mo, d, h, mi) -> "$y-$mo-$d $h:$mi" } ?: videoName
    return String.format(Locale.US, "%s \u00b7 %.0f MB", name, sizeBytes / BYTES_PER_MB)
}

/**
 * Help improve tracking (Android SPEC A-D11): pick a recorded round, watch it, describe it, agree to the terms and save
 * it as a zip, which the player then uploads at [page] in their browser. The app itself sends nothing.
 */
@Composable
fun ContributeScreen(
    contributions: Contributions,
    textScale: Float,
    ballCount: Int,
    recording: Boolean,
    onRecording: (Boolean) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    page: String = SUBMISSION_PAGE,
) {
    var rounds by remember { mutableStateOf<List<RecordedRound>?>(null) }
    // Saved, as the form is: the activity may be made again behind the file picker, whose answer must find the form.
    var pickedName by rememberSaveable { mutableStateOf<String?>(null) }
    val picked = rounds?.find { it.video.name == pickedName }
    val packing = contributions.state.collectAsStateWithLifecycle().value == PackState.Packing
    var deleting by remember { mutableStateOf<RecordedRound?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(contributions) { rounds = contributions.rounds() }

    // Back goes to the list first, then closes the screen. Not while a file is saved: its result belongs to this clip.
    val back = {
        if (packing) {
            Unit
        } else if (picked != null) {
            pickedName = null
        } else {
            onClose()
        }
    }
    BackHandler(onBack = back)
    deleting?.let { round ->
        ConfirmDelete({ deleting = null }) {
            deleting = null
            scope.launch {
                contributions.delete(round)
                rounds = contributions.rounds()
            }
        }
    }
    // It takes every touch, so none reaches the controls under it.
    Column(
        modifier
            .background(PANEL)
            .pointerInput(Unit) { detectTapGestures {} }
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Help improve tracking",
                Modifier.weight(1f).semantics { heading() },
                color = Color.White,
                fontSize = 22.sp * textScale,
                fontWeight = FontWeight.Bold,
            )
            Button(onClick = back, enabled = !packing, modifier = Modifier.heightIn(min = TOUCH_MIN)) {
                Text(if (picked == null) "Done" else "Back")
            }
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // There is no Surface here to set it, and the shared rows (SwitchRow) take their color from it.
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                val round = picked
                if (round == null) {
                    RoundList(rounds, textScale, recording, onRecording, { deleting = it }) {
                        contributions.reset()
                        pickedName = it.video.name
                    }
                } else {
                    ClipForm(contributions, round, ballCount, textScale, page)
                }
            }
        }
    }
}

@Composable
private fun Line(
    text: String,
    textScale: Float,
    modifier: Modifier = Modifier,
    color: Color = Color.White,
) = Text(text, modifier, color = color, fontSize = 15.sp * textScale)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.RoundList(
    rounds: List<RecordedRound>?,
    textScale: Float,
    recording: Boolean,
    onRecording: (Boolean) -> Unit,
    delete: (RecordedRound) -> Unit,
    pick: (RecordedRound) -> Unit,
) {
    Line(
        "Videos of rounds where balls were missed or mixed up help the most, and so do new rooms, lights and balls. " +
            "Record a round of about a minute, choose it here and save it as a file, which you then send in your browser. " +
            "The app itself sends nothing.",
        textScale,
    )
    SwitchRow("Record the camera in rounds", recording, onChange = onRecording)
    Line("About 120 MB a minute, without sound. Recordings stay on this phone until you delete them.", textScale, color = MUTED)
    if (rounds == null) return
    if (rounds.isEmpty()) Line("No recorded rounds yet. Switch recording on and play a round.", textScale, color = MUTED)
    for (round in rounds) {
        FlowRow(
            Modifier.fillMaxWidth().background(CARD, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Line(roundLabel(round.video.name, round.sizeBytes), textScale, Modifier.weight(1f))
            TextButton(onClick = { delete(round) }, modifier = Modifier.heightIn(min = TOUCH_MIN)) {
                Text("Delete", color = MaterialTheme.colorScheme.error)
            }
            Button(onClick = { pick(round) }, modifier = Modifier.heightIn(min = TOUCH_MIN)) { Text("Choose") }
        }
    }
}

@Composable
private fun ColumnScope.ClipForm(
    contributions: Contributions,
    round: RecordedRound,
    startBalls: Int,
    textScale: Float,
    page: String,
) {
    val state by contributions.state.collectAsStateWithLifecycle()
    var watching by remember { mutableStateOf(false) }
    var ballCount by rememberSaveable { mutableStateOf(startBalls.coerceIn(CLIP_BALL_COUNTS)) }
    // Not chosen at first: an answer already filled in would be sent unread, and mislabel the clip.
    var balls by rememberSaveable { mutableStateOf<BallKind?>(null) }
    var lighting by rememberSaveable { mutableStateOf<Lighting?>(null) }
    var note by rememberSaveable { mutableStateOf("") }
    val details = balls?.let { b -> lighting?.let { l -> ClipDetails(ballCount, b, l, note) } }
    var agreed by rememberSaveable { mutableStateOf(List(CONSENT_TERMS.size) { false }) }
    val id = rememberSaveable { submissionId(SecureRandom()) }
    val save =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
            if (uri != null && details != null) contributions.pack(uri, id, round, details)
        }

    (state as? PackState.Saved)?.let {
        SavedCard(it.id, textScale, page)
        return
    }
    Line(roundLabel(round.video.name, round.sizeBytes), textScale)
    OutlinedButton(onClick = { watching = !watching }, modifier = Modifier.heightIn(min = TOUCH_MIN)) {
        Text(if (watching) "Hide the video" else "Watch what you will send")
    }
    if (watching) ClipVideo(round.video)
    if (round.sizeBytes > MAX_SUBMISSION_BYTES) {
        Line(
            "This round is too long to send. The limit is 500 MB, about four minutes. Please choose a shorter one.",
            textScale,
            color = Color.Yellow,
        )
        return
    }

    Chips("Balls", CLIP_BALL_COUNTS.toList(), ballCount, textScale, { "$it" }) { ballCount = it }
    Chips("Kind", BallKind.entries, balls, textScale, { it.label }) { balls = it }
    Chips("Light", Lighting.entries, lighting, textScale, { it.label }) { lighting = it }
    OutlinedTextField(
        value = note,
        onValueChange = { note = it.take(MAX_NOTE_LENGTH) },
        label = { Text("What went wrong, ball colors (optional)") },
        modifier = Modifier.fillMaxWidth(),
    )
    for ((i, term) in CONSENT_TERMS.withIndex()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = TOUCH_MIN)
                .toggleable(value = agreed[i], role = Role.Checkbox, onValueChange = { on ->
                    agreed =
                        agreed.mapIndexed { j, was -> if (j == i) on else was }
                }),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Checkbox(checked = agreed[i], onCheckedChange = null)
            Line(term, textScale)
        }
    }
    Line(
        "The file holds the video, the tracker's log of the round, when it was recorded, your answers above, your phone's " +
            "model and the app's version. Your name and location are not added.",
        textScale,
        color = MUTED,
    )
    if (details == null) Line("Choose the kind of balls and the light to save the file.", textScale, color = Color.Yellow)
    Button(
        onClick = { save.launch(submissionFileName(id)) },
        enabled = details != null && agreed.all { it } && state != PackState.Packing,
        modifier = Modifier.heightIn(min = TOUCH_MIN),
    ) { Text(if (state == PackState.Packing) "Saving..." else "Save the file") }
    (state as? PackState.Failed)?.let {
        Line("Not saved: ${it.why}", textScale, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Color.Yellow)
    }
}

/** The last step: where to send the saved zip, and the ID that finds it again. */
@Composable
private fun SavedCard(
    id: String,
    textScale: Float,
    page: String,
) {
    val browser = LocalUriHandler.current
    var noBrowser by remember { mutableStateOf(false) }
    Line("Saved as ${submissionFileName(id)}. It has not been sent yet.", textScale)
    if (page.isEmpty()) {
        Line("There is no page to send it to yet.", textScale, color = Color.Yellow)
    } else {
        Line("Now open the page and add the file there. It is a large file, so use Wi-Fi.", textScale)
        Button(
            // Thrown when no app opens web addresses.
            onClick = { noBrowser = runCatching { browser.openUri(page) }.isFailure },
            modifier = Modifier.heightIn(min = TOUCH_MIN),
        ) { Text("Open the page") }
        Line(page, textScale, color = MUTED)
        if (noBrowser) Line("No browser found on this phone. Open the address above on another device.", textScale, color = Color.Yellow)
    }
    Line("Keep the ID $id: with it you can ask us to delete the video.", textScale)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Chips(
    label: String,
    choices: List<T>,
    now: T?,
    textScale: Float,
    text: (T) -> String,
    pick: (T) -> Unit,
) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Line(label, textScale, Modifier.widthIn(min = 56.dp))
        for (c in choices) {
            FilterChip(
                selected = c == now,
                onClick = { pick(c) },
                label = { Text(text(c), fontSize = 15.sp * textScale) },
                modifier = Modifier.heightIn(min = TOUCH_MIN),
            )
        }
    }
}

/** Plays the recording over and over. It has no sound, so music from another app keeps playing. */
@Composable
private fun ClipVideo(video: File) {
    Box(Modifier.widthIn(max = 480.dp).fillMaxWidth().aspectRatio(VIDEO_ASPECT)) {
        AndroidView(
            factory = { context ->
                VideoView(context).apply {
                    setAudioFocusRequest(AudioManager.AUDIOFOCUS_NONE)
                    setOnPreparedListener { it.isLooping = true }
                    setVideoPath(video.absolutePath)
                    start()
                }
            },
            onRelease = { it.stopPlayback() },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun ConfirmDelete(
    cancel: () -> Unit,
    delete: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = cancel,
        title = { Text("Delete this recording?") },
        text = { Text("Its video and track log are removed from this phone. The round stays in your history.") },
        confirmButton = {
            TextButton(onClick = delete, modifier = Modifier.heightIn(min = TOUCH_MIN)) {
                Text("Delete", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = cancel, modifier = Modifier.heightIn(min = TOUCH_MIN)) { Text("Cancel") } },
    )
}
