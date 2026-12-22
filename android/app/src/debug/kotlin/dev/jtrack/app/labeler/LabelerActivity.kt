package dev.jtrack.app.labeler

import android.app.Application
import android.os.Bundle
import android.text.format.Formatter
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.jtrack.app.detect.OnnxDetector
import dev.jtrack.core.detect.YuvColorSpace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.Executors

/** The labeler open on screen, if any. */
sealed interface LabelerSession {
    val frames: VideoFrames

    class Balls(
        val labeler: BallLabeler,
    ) : LabelerSession {
        override val frames get() = labeler.frames
    }

    class Peaks(
        val labeler: PeakLabeler,
    ) : LabelerSession {
        override val frames get() = labeler.frames
    }
}

/**
 * Owns the threads and the open labeler, so they outlive rotation and folding. Debug builds only (this source set):
 * a dev tool like the web's `labeler.html` and `peaks.html`, never in a release.
 */
class LabelerViewModel(
    app: Application,
) : AndroidViewModel(app) {
    val files = LabelerFiles(app)
    private val decode: ExecutorCoroutineDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val detect: ExecutorCoroutineDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val saveThread: ExecutorCoroutineDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    /** File writes: not cancelled when a labeler closes, so the last save always lands. */
    private val saves = CoroutineScope(SupervisorJob() + saveThread)

    var clips by mutableStateOf<List<ClipEntry>>(emptyList())
        private set
    var session by mutableStateOf<LabelerSession?>(null)
        private set
    var opening by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** The suggestion model, one per color space (the letterbox converts YUV with it); loaded on first use. */
    private val models = HashMap<YuvColorSpace, SuggestModel?>()

    fun refresh() {
        viewModelScope.launch { clips = withContext(Dispatchers.IO) { files.clips() } }
    }

    fun openBalls(entry: ClipEntry) =
        open(entry) { frames ->
            val labels = withContext(Dispatchers.IO) { files.loadLabels(frames.file.name) }
            val labeler = BallLabeler(files, frames, viewModelScope, decode, saves) { models[frames.colorSpace] }
            labeler.open(labels)
            loadModel(labeler)
            LabelerSession.Balls(labeler)
        }

    fun openPeaks(entry: ClipEntry) =
        open(entry) { frames ->
            val peaks = withContext(Dispatchers.IO) { files.loadPeaks(frames.file.name) }
            PeakLabeler(files, frames, viewModelScope, decode, saves).also { it.open(peaks) }.let { LabelerSession.Peaks(it) }
        }

    private fun open(
        entry: ClipEntry,
        start: suspend (VideoFrames) -> LabelerSession,
    ) {
        if (opening || session != null) return
        opening = true
        error = null
        viewModelScope.launch {
            var frames: VideoFrames? = null
            runCatching {
                frames = withContext(decode) { VideoFrames(entry.file) }
                session = start(checkNotNull(frames))
            }.onFailure { e ->
                frames?.let { f -> withContext(decode) { f.close() } }
                error = "Could not open ${entry.file.name}: ${e.message}"
            }
            opening = false
        }
    }

    private fun loadModel(labeler: BallLabeler) {
        val space = labeler.frames.colorSpace
        if (models.containsKey(space)) {
            labeler.modelStatus = modelText(models[space])
            return
        }
        viewModelScope.launch {
            val model =
                runCatching {
                    withContext(detect) {
                        OnnxDetector(getApplication(), MODEL_ASSET, MODEL_SIZE_PX, colorSpace = space, mergeAcrossClasses = false)
                    }
                }.getOrNull()?.let { SuggestModel(it, detect) }
            models[space] = model
            labeler.modelStatus = modelText(model)
            if (model != null) labeler.suggestFromModel(false)
        }
    }

    private fun modelText(model: SuggestModel?) =
        if (model == null) "Model: none (the app's $MODEL_ASSET did not load)" else "Model: the app's ball-$MODEL_SIZE_PX, colors"

    fun close() {
        val s = session ?: return
        when (s) {
            is LabelerSession.Balls -> s.labeler.close()
            is LabelerSession.Peaks -> s.labeler.close()
        }
        session = null
        viewModelScope.launch {
            withContext(decode) { s.frames.close() }
            refresh()
        }
    }

    override fun onCleared() {
        val s = session
        session = null
        // On the decode thread, after any frame it is decoding; then the threads end once their queued work is done.
        if (s != null) decode.executor.execute { s.frames.close() }
        models.values.forEach { m -> m?.let { detect.executor.execute { it.detector.close() } } }
        decode.close()
        detect.close()
        saveThread.close()
    }

    private companion object {
        const val MODEL_ASSET = "models/ball-416.onnx"
        const val MODEL_SIZE_PX = 416
    }
}

/** Debug builds' second launcher entry: the ball and peak labelers for the app's recorded videos. */
class LabelerActivity : ComponentActivity() {
    private val model: LabelerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    LabelerApp(model)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        model.refresh() // a video may have been recorded or pushed meanwhile
    }
}

@Composable
private fun LabelerApp(model: LabelerViewModel) {
    when (val s = model.session) {
        is LabelerSession.Balls -> {
            BackHandler { model.close() }
            BallLabelerScreen(s.labeler, onClose = model::close)
        }

        is LabelerSession.Peaks -> {
            BackHandler { model.close() }
            PeakLabelerScreen(s.labeler, onClose = model::close)
        }

        null -> ClipList(model)
    }
}

@Composable
private fun ClipList(model: LabelerViewModel) {
    LaunchedEffect(Unit) { model.refresh() }
    val context = androidx.compose.ui.platform.LocalContext.current
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Labelers (dev)", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = model::refresh) { Text("Refresh") }
        }
        Text(
            "Videos the app recorded (Record the camera in rounds) and clips pushed to its files folder. Labels are saved " +
                "on the phone as you go, in the same files as the web labelers: labels/ and peaks/ in " +
                "${model.files.root.absolutePath}. Copy them to fixtures-private/ with adb pull (docs/android.md).",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        model.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (model.opening) Text("Opening…")
        if (model.clips.isEmpty()) {
            Text("No videos yet. Turn on Settings > Advanced > Record the camera in rounds, and play a round.")
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(model.clips, key = { it.file.absolutePath }) { entry ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(entry.file.name, fontFamily = FontFamily.Monospace)
                            val date =
                                DateFormat
                                    .getDateTimeInstance(
                                        DateFormat.SHORT,
                                        DateFormat.SHORT,
                                    ).format(Date(entry.file.lastModified()))
                            val where = if (entry.file.parentFile?.name == "rounds") "rounds/" else "files/"
                            Text(
                                "$where · $date · ${Formatter.formatShortFileSize(context, entry.file.length())} · " +
                                    "${countText(entry.labeledFrames, "frame")} labeled · ${countText(entry.peaks, "peak")}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Button(onClick = { model.openBalls(entry) }, enabled = !model.opening) { Text("Balls") }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = { model.openPeaks(entry) }, enabled = !model.opening) { Text("Peaks") }
                    }
                }
            }
        }
    }
}

private fun countText(
    n: Int?,
    what: String,
) = when (n) {
    null -> "? ${what}s (unreadable file)"
    1 -> "1 $what"
    else -> "$n ${what}s"
}
