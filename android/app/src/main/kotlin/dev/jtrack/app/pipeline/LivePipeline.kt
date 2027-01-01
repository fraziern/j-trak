package dev.jtrack.app.pipeline

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.hardware.camera2.CameraAccessException
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import dev.jtrack.app.BuildConfig
import dev.jtrack.app.audio.BeatMetronome
import dev.jtrack.app.audio.Haptics
import dev.jtrack.app.audio.Speech
import dev.jtrack.app.audio.Tones
import dev.jtrack.app.capture.Camera2Source
import dev.jtrack.app.capture.CameraClosedException
import dev.jtrack.app.capture.ClipSource
import dev.jtrack.app.capture.Exposure
import dev.jtrack.app.capture.FramePacer
import dev.jtrack.app.capture.FrameRecorder
import dev.jtrack.app.capture.FrameSlot
import dev.jtrack.app.capture.FrameSource
import dev.jtrack.app.capture.cameraAccessText
import dev.jtrack.app.capture.firstFrameLogSec
import dev.jtrack.app.capture.shutterNs
import dev.jtrack.app.capture.shutterText
import dev.jtrack.app.contribute.Contributions
import dev.jtrack.app.data.ImportResult
import dev.jtrack.app.data.RoundDatabase
import dev.jtrack.app.data.RoundRepository
import dev.jtrack.app.data.stillUrl
import dev.jtrack.app.detect.DetectionResult
import dev.jtrack.app.detect.Detector
import dev.jtrack.app.detect.OnnxDetector
import dev.jtrack.app.settings.previewCap
import dev.jtrack.core.detect.Cadence
import dev.jtrack.core.detect.Detection
import dev.jtrack.core.detect.YuvColorSpace
import dev.jtrack.core.detect.slowDetectorWarning
import dev.jtrack.core.detect.uprightHeight
import dev.jtrack.core.detect.uprightWidth
import dev.jtrack.core.detect.yuvToUprightArgb
import dev.jtrack.core.game.APP_ANDROID
import dev.jtrack.core.game.APP_WEB
import dev.jtrack.core.game.FinishedRound
import dev.jtrack.core.game.RoundRecord
import dev.jtrack.core.game.StoredRound
import dev.jtrack.core.game.storedRound
import dev.jtrack.core.util.Ema
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/** The lines of the HUD. */
data class HudState(
    val camera: String = "-",
    val captureFps: Double = 0.0,
    val detectMs: String = "-",
    val cadence: String = "-",
    val detectionsPerSec: Double = 0.0,
    val boxes: Int = 0,
    val thermal: String = "-",
    /** The battery's temperature and the thermal headroom, read every 10 s ("battery 30.4 C headroom 0.69"). */
    val temperature: String = "-",
    /** The latest frame's exposure ("1/100 s ISO 1250 fixed"). */
    val exposure: String = "-",
    val warning: String? = null,
    val error: String? = null,
)

/** The round that just ended, as saved, and the rounds of this app before it (for the dashboard's comparison). */
class ShownRound(
    val round: StoredRound,
    val earlier: List<RoundRecord>,
)

/**
 * A saved round opened from the history: its detail, with this app's rounds before it for the comparison (a web round
 * is compared with web rounds). Null if it has no detail.
 */
suspend fun RoundRepository.shownRoundOf(record: RoundRecord): ShownRound? {
    val detail = detail(record.endedAtMs) ?: return null
    val app = record.app ?: APP_WEB
    val earlier = records().filter { (it.app ?: APP_WEB) == app && it.endedAtMs < record.endedAtMs }
    return ShownRound(StoredRound(record, detail), earlier)
}

/** What the live screen draws: the latest upright picture and the latest detections (upright source pixels). */
class LiveView(
    val picture: Bitmap,
    val detections: List<Detection>,
    val uprightWidthPx: Int,
    val uprightHeightPx: Int,
    val mirrored: Boolean,
    val sequence: Long,
    val game: GameView? = null,
)

/**
 * Camera, detector and preview threads of the live screen. Owned by a ViewModel so rotation and folding do not
 * restart it. The camera thread decides, per frame, whether the detector is due (the core `Cadence`) and hands
 * frames over through one-slot hand-offs that never queue.
 */
class LivePipeline(
    private val appContext: Context,
) {
    private val hudFlow = MutableStateFlow(HudState())
    private val viewFlow = MutableStateFlow<LiveView?>(null)
    val hud: StateFlow<HudState> get() = hudFlow
    val view: StateFlow<LiveView?> get() = viewFlow

    /** The display's rotation in degrees (0, 90, 180, 270); the activity keeps it current. */
    @Volatile var displayRotationDeg = 0

    private val cadence = Cadence()

    /** The detector rests now (camera thread writes, for the HUD). */
    @Volatile private var resting = false

    /** Plays the delayed hit and miss sounds (the beep delay). */
    private val mainHandler = Handler(Looper.getMainLooper())
    private val speech = Speech(appContext)
    val game =
        LiveGame().also {
            it.sounds = Tones(appContext.assets)
            it.metronome = BeatMetronome()
            it.speech = speech
            it.haptics = Haptics(appContext)
            it.schedule = { ms, action -> mainHandler.postDelayed(action, ms) }
            it.onRoundLog = ::saveRoundLog
            it.onRoundBegan = {
                roundCamera = current?.camera
                roundThreads = current?.detectThreads
                roundStartExposure = roundCamera?.exposure
                takeStill()
                beginRecording()
            }
            it.onRoundFinished = ::saveRound
            it.onRoundCanceled = { current?.let { r -> finishRecording(r, release = false) } }
        }

    val history = RoundRepository(RoundDatabase.get(appContext))

    /** The still of the current round's first frame (a JPEG data URL); made on [saver], which saves the round after. */
    @Volatile private var still: String? = null

    private val shownRoundFlow = MutableStateFlow<ShownRound?>(null)

    /** The finished round the dashboard shows, once it is made (a moment after its summary); null from the next start. */
    val shownRound: StateFlow<ShownRound?> get() = shownRoundFlow

    /** Round start: copies the picture now, and makes the JPEG off the camera thread. */
    private fun takeStill() {
        val picture = viewFlow.value?.picture?.copy(Bitmap.Config.ARGB_8888, false)
        still = null
        shownRoundFlow.value = null
        saver.execute { still = picture?.let { stillUrl(it) } }
    }

    private fun saveRound(round: FinishedRound) {
        val mirrored = viewFlow.value?.mirrored ?: round.mirrored
        saver.execute {
            val stored = storedRound(round.copy(stillUrl = still, mirrored = mirrored))
            try {
                // Compared with this app's earlier rounds only: the two apps' scores are not comparable.
                val earlier =
                    runBlocking { history.records() }
                        .filter { it.app == APP_ANDROID && it.endedAtMs < stored.record.endedAtMs }
                shownRoundFlow.value = ShownRound(stored, earlier)
                runBlocking { history.save(stored) }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                // Whatever went wrong, the camera thread's next round must still work.
                Log.w("jtrak", "round not saved to the history", e)
            }
        }
    }

    private val saver = Executors.newSingleThreadExecutor()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val historyNoteFlow = MutableStateFlow<String?>(null)

    /** The recorded rounds a player can pack and send in (SPEC A-D11). */
    val contributions =
        Contributions(appContext, ioScope) {
            // The last round's video and log may still be being written: wait for them.
            recorderJobs.submit(Runnable {}).get()
            saver.submit(Runnable {}).get()
            roundsDir()
        }

    /** What the last history export or import did, for the settings sheet. */
    val historyNote: StateFlow<String?> get() = historyNoteFlow

    /** Writes the whole history (every round with its detail) to the file [uri] the player chose. */
    fun exportHistory(uri: Uri) {
        historyNoteFlow.value = "Exporting..."
        ioScope.launch {
            historyNoteFlow.value =
                try {
                    val out = appContext.contentResolver.openOutputStream(uri, "wt") ?: error("the file cannot be written")
                    val n = out.bufferedWriter().use { history.export(it) }
                    "Exported $n ${if (n == 1) "round" else "rounds"}"
                } catch (e: java.io.IOException) {
                    Log.w("jtrak", "history export failed", e)
                    "Export failed: ${e.message}"
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    Log.w("jtrak", "history export failed", e)
                    "Export failed: ${e.message}"
                }
        }
    }

    /** Adds the rounds of the export file [uri] (from either app) that are not in the history yet. */
    fun importHistory(uri: Uri) {
        historyNoteFlow.value = "Importing..."
        ioScope.launch {
            historyNoteFlow.value =
                try {
                    val input = appContext.contentResolver.openInputStream(uri)
                    if (input == null) {
                        "Import failed: the file cannot be read"
                    } else {
                        importResultText(input.bufferedReader(Charsets.UTF_8).use { history.import(it) })
                    }
                } catch (e: java.io.IOException) {
                    Log.w("jtrak", "history import failed", e)
                    "Import failed: ${e.message}"
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    Log.w("jtrak", "history import failed", e)
                    "Import failed: ${e.message}"
                } catch (_: OutOfMemoryError) {
                    "Import failed: the file is too big for this phone's memory"
                }
        }
    }

    private fun importResultText(r: ImportResult): String =
        when {
            r.added == 0 && r.alreadyHere == 0 -> "No rounds found in that file"
            r.added == 0 -> "Nothing new: all ${r.alreadyHere} rounds are already here"
            else ->
                "Added ${r.added} ${if (r.added == 1) "round" else "rounds"}" +
                    (if (r.alreadyHere > 0) ", ${r.alreadyHere} already here" else "") +
                    (if (r.withoutDetail > 0) ", ${r.withoutDetail} without a dashboard" else "")
        }

    private val savedRoundFlow = MutableStateFlow<String?>(null)

    /** The summary's line about the last finished round's track log (saved under the app's files folder), or null. */
    val savedRound: StateFlow<String?> get() = savedRoundFlow

    private fun roundsDir() = File(appContext.getExternalFilesDir(null), "rounds").also { it.mkdirs() }

    /** The camera's exposure as the round began, for the round log. */
    @Volatile private var roundStartExposure: Exposure? = null

    /** The round's camera and detector threads: a round the camera's loss ends is saved when no run is current. */
    @Volatile private var roundCamera: FrameSource? = null

    @Volatile private var roundThreads: Int? = null

    /** The log's `meta.camera`: the shutter setting and the exposure at the round's start and end. */
    private fun cameraMeta(): String {
        fun e(x: Exposure?) = if (x == null) "null" else "{\"exposureNs\":${x.exposureNs},\"iso\":${x.iso},\"auto\":${x.auto}}"
        val shutter = shutterText(game.options().prefs.shutter)
        return "{\"shutter\":\"$shutter\",\"start\":${e(roundStartExposure)},\"end\":${e(roundCamera?.exposure)}}"
    }

    /** The log's `meta.speed`: the heat-test settings the round was played with (0: no cap). */
    private fun speedMeta(): String {
        val p = game.options().prefs
        return "{\"previewPerSec\":${p.previewPerSec},\"detectPerSec\":${p.detectPerSec},\"threads\":$roundThreads}"
    }

    private fun saveRoundLog(logJson: String) {
        savedRoundFlow.value = null
        current?.let { finishRecording(it, release = false) }
        // Android only: the camera's exposure, put first in the meta (the log is too big to parse again here).
        val json = logJson.replaceFirst("\"meta\":{", "\"meta\":{\"camera\":${cameraMeta()},\"speed\":${speedMeta()},")
        saver.execute {
            val dir = roundsDir()
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val file = File(dir, "round-$stamp.log.json")
            savedRoundFlow.value =
                try {
                    file.writeText(json)
                    Log.i("jtrak", "ROUND LOG ${file.absolutePath}")
                    "Log saved: rounds/${file.name}"
                } catch (e: java.io.IOException) {
                    Log.w("jtrak", "round log not saved", e)
                    "Log not saved: ${e.message}"
                }
        }
    }

    /** Everything one start..stop of the camera owns, so a late stop or restart can never touch another run's state. */
    private class Run {
        val detectSlot = FrameSlot()
        val previewSlot = FrameSlot()

        @Volatile var camera: FrameSource? = null
        val threads = ArrayList<Thread>()

        /** The camera recorder, when "Record the camera in rounds" was on as the run started. */
        @Volatile var recorder: FrameRecorder? = null

        /** The round being recorded; read and written on [recorderJobs] only. */
        var recording: Recording? = null

        @Volatile var alive = true

        /** For the game, which asks under its own lock. */
        val isAlive = { alive }

        /** When the last picture came (System.nanoTime), or the camera began streaming; 0 before that. */
        @Volatile var lastFrameNs = 0L

        /** The threads this run's detector was made with. */
        @Volatile var detectThreads = 0

        /** Spaces the preview's pictures; camera thread only. */
        val previewPacer = FramePacer()
    }

    /** A round's video: its file name and the rotation that turns it upright. */
    private class Recording(
        val name: String,
        val rotationDeg: Int,
        val logStartSensorNs: Long?,
        /** Added to the video's timestamps to put them on the camera's clock (see [encoderClockOffsetNs]). */
        val clockOffsetNs: Long,
    )

    /**
     * The camera gives the encoder its frames on the monotonic clock (no time asleep) even when the camera's own
     * timestamps, and so the track log, are on the boot clock ("realtime" source); measured on the Fold, the two were
     * 10 days apart. Their difference now (stable while the phone is awake) puts the video back on the log's clock.
     */
    private fun encoderClockOffsetNs(timestampSource: String): Long =
        if (timestampSource == "realtime") android.os.SystemClock.elapsedRealtimeNanos() - System.nanoTime() else 0L

    /** Starts and ends recordings off the camera thread (making and finishing an MP4 takes a while). */
    private val recorderJobs = Executors.newSingleThreadExecutor()

    /**
     * Round start: if this run records, names the round's video (the track log's clip) and starts writing it. Called on
     * the camera thread.
     */
    private fun beginRecording() {
        val run = current
        val camera = run?.camera
        val recorder = run?.recorder
        val info = camera?.info
        // The setting is asked again: Reset app switches it off without a restart, so this run still has its recorder.
        val on = game.options().prefs.recordCamera
        if (!on || run == null || recorder == null || info == null || !camera.canRecord) {
            game.roundClip = null
            return
        }
        val name = "round-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}.mp4"
        val rotation = camera.uprightRotationDeg(displayRotationDeg)
        val logStart = game.logStartSensorNs()
        game.roundClip = name
        recorderJobs.execute {
            if (!run.alive || run.recording != null) return@execute
            val file = File(roundsDir(), name)
            try {
                recorder.start(file, rotation)
                if (camera.setRecording(true)) {
                    run.recording = Recording(name, rotation, logStart, encoderClockOffsetNs(info.timestampSource))
                    Log.i(TAG, "RECORDING ${file.absolutePath}")
                } else {
                    recorder.stop()
                    file.delete()
                    game.roundClip = null
                }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                // A failed recording must not stop the round.
                Log.w(TAG, "recording did not start", e)
                runCatching { recorder.stop() }
                file.delete()
                game.roundClip = null
            }
        }
    }

    /**
     * Ends [run]'s recording, if one is going, and writes its sidecar `round-....video.json` (what ties the video to
     * the track log's clock); with [release], frees the recorder too (the run is over).
     */
    private fun finishRecording(
        run: Run,
        release: Boolean,
    ) {
        recorderJobs.execute {
            val rec = run.recording
            run.recording = null
            val recorder = run.recorder
            if (rec != null && recorder != null) {
                run.camera?.setRecording(false)
                // A stop that throws failed on readying the next file, so this one may be fine: keep it.
                val finished = runCatching { recorder.stop() }.onFailure { Log.w(TAG, "recorder not ready again", it) }.getOrDefault(true)
                if (finished) {
                    writeVideoSidecar(rec, recorder.firstFrameSensorNs?.let { it + rec.clockOffsetNs }, recorder.measuredFps())
                } else {
                    File(roundsDir(), rec.name).delete() // unplayable, and it would only fill the phone
                }
            }
            if (release) {
                runCatching { recorder?.release() }
                run.recorder = null
            }
        }
    }

    private fun writeVideoSidecar(
        rec: Recording,
        firstFrameSensorNs: Long?,
        fps: Double?,
    ) {
        val firstLogSec = firstFrameLogSec(firstFrameSensorNs, rec.logStartSensorNs)
        val json =
            org.json
                .JSONObject()
                .put("video", rec.name)
                .put("rotationDeg", rec.rotationDeg)
                .put("fps", fps ?: org.json.JSONObject.NULL)
                .put("firstFrameSensorNs", firstFrameSensorNs ?: org.json.JSONObject.NULL)
                .put("logStartSensorNs", rec.logStartSensorNs ?: org.json.JSONObject.NULL)
                .put("encoderClockOffsetNs", rec.clockOffsetNs)
                // The track log's time of the video's first frame: log time = video time + this.
                .put("firstFrameLogSec", firstLogSec ?: org.json.JSONObject.NULL)
        val file = File(roundsDir(), rec.name.removeSuffix(".mp4") + ".video.json")
        try {
            file.writeText(json.toString(2))
        } catch (e: java.io.IOException) {
            Log.w(TAG, "video sidecar not saved", e)
        }
    }

    /**
     * "Record the camera in rounds" or the detector's threads changed: the camera restarts (idle only) so its session
     * has the recorder or not, and a new detector is made.
     */
    fun restartCamera() {
        val run =
            synchronized(lifecycle) {
                if (!wanted || clipActive) return
                current.also { current = null }
            } ?: return
        shutdown(run)
        startIfWanted()
    }

    /** Switches "Record the camera in rounds". */
    fun recordCamera(on: Boolean) {
        game.changeOptions { c -> c.copy(prefs = c.prefs.copy(recordCamera = on)) }
        restartCamera()
    }

    private val lifecycle = Any()

    @Volatile private var current: Run? = null

    /** The screen wants the camera (between [start] and [stop]); a lost camera is then opened again. */
    @Volatile private var wanted = false

    /**
     * The player is using this app, not the one beside it in split screen. A lost camera is only opened again while
     * they are: otherwise the app would take it back from the one they switched to.
     */
    @Volatile var inUse = true

    /** Failed or lost cameras since one last streamed, for the wait before the next try. */
    @Volatile private var failures = 0

    /** A dev clip run is going; stopping the camera pipeline does not end it (the activity may stop and restart). */
    @Volatile private var clipActive = false

    @Volatile private var latestDetections: DetectionResult? = null

    // Stats, written by several threads
    private val stats = Object()
    private var captured = 0L
    private var firstTsNs = -1L
    private var lastTsNs = 0L
    private var detected = 0L
    private val preMs = Ema(EMA_ALPHA)
    private val runMs = Ema(EMA_ALPHA)
    private val postMs = Ema(EMA_ALPHA)
    private val roundTripMs = Ema(EMA_ALPHA)

    /** The preview pictures' conversion time, and how many were shown since the last log line (guarded by [stats]). */
    private val previewMs = Ema(EMA_ALPHA)
    private var previewsShown = 0
    private var rounds = 0
    private var boxCount = 0
    private var windowDetections = 0L
    private var windowStartNs = 0L

    /** Starts the camera, detector and preview threads. Safe to call again after [stop]; a second call while running does nothing. */
    fun start() {
        synchronized(lifecycle) { wanted = true }
        startIfWanted()
    }

    /** Starts a run unless one is going or [stop] has been called: a retry must not undo a stop. */
    private fun startIfWanted() {
        val run =
            synchronized(lifecycle) {
                if (!wanted || current != null || clipActive) return
                Run().also { current = it }
            }
        resetStats()
        game.reset()
        Thread({ startBlocking(run) }, "pipeline-start").start()
    }

    private fun startBlocking(run: Run) {
        var opening: FrameSource? = null
        try {
            val threads = game.options().prefs.detectThreads
            run.detectThreads = threads
            // The demo build plays a clip in place of the camera (docs/android.md).
            val clip =
                if (BuildConfig.DEMO) {
                    ClipSource(File(appContext.getExternalFilesDir(null), DEMO_CLIP), { onCameraLost(run, it) }) { image, ns ->
                        onImage(run, image, ns)
                    }
                } else {
                    null
                }
            val colors = clip?.colorSpace ?: YuvColorSpace.BT601_FULL
            val detector = OnnxDetector(appContext, "models/ball-416.onnx", MODEL_SIZE_PX, threads, colorSpace = colors)
            val source =
                synchronized(lifecycle) {
                    if (!run.alive) {
                        // stop() came while the model loaded
                        detector.close()
                        return
                    }
                    // An encoder that cannot be made only costs the recording, never the camera.
                    val recorder =
                        if (game.options().prefs.recordCamera) {
                            runCatching { FrameRecorder(Camera2Source.WIDTH_PX, Camera2Source.HEIGHT_PX, RECORD_FPS) }
                                .onFailure { Log.w(TAG, "no camera recorder", it) }
                                .getOrNull()
                        } else {
                            null
                        }
                    run.recorder = recorder
                    (clip ?: Camera2Source(appContext, { onCameraLost(run, it) }, recorder?.surface) { onImage(run, it) }).also {
                        opening = it
                        run.camera = it
                        run.threads.add(Thread({ detectLoop(run, detector) }, "detect").also(Thread::start))
                        run.threads.add(Thread({ previewLoop(run) }, "preview").also(Thread::start))
                        run.threads.add(Thread({ hudLoop(run) }, "hud").also(Thread::start))
                    }
                }
            source.start()
            if (!run.alive) {
                source.stop()
                return
            }
            val info = checkNotNull(source.info)
            if (run.lastFrameNs == 0L) run.lastFrameNs = System.nanoTime()
            hudFlow.update {
                it.copy(
                    camera =
                        "${info.cameraId} ${info.facing} ${info.widthPx}x${info.heightPx} ${info.fpsRange} ts ${info.timestampSource}" +
                            recordText(run, source),
                    error = null, // the last camera's
                )
            }
        } catch (t: Throwable) {
            opening?.stop()
            if (!run.alive) return // stopped while it opened: not an error
            Log.e(TAG, "start failed", t)
            cameraGone(run, startFailureText(t))
        }
    }

    private fun startFailureText(t: Throwable): String =
        when (t) {
            is CameraClosedException -> t.message.orEmpty()
            is CameraAccessException -> cameraAccessText(t.reason)
            else -> "the camera or detector did not start (${t.message})"
        }

    private fun recordText(
        run: Run,
        source: FrameSource,
    ): String =
        when {
            run.recorder == null -> ""
            source.canRecord -> " | records rounds"
            else -> " | cannot record"
        }

    /** The camera stopped by itself: another app took it, it failed (camera thread), or no pictures come (HUD thread). */
    private fun onCameraLost(
        run: Run,
        why: String,
    ) {
        // Not on the camera's own thread, which the shutdown ends.
        Thread({ cameraGone(run, why) }, "camera-lost").start()
    }

    /** Ends [run] and its round, says so, and tries the camera again after a while if the screen still wants it. */
    private fun cameraGone(
        run: Run,
        why: String,
    ) {
        synchronized(lifecycle) {
            if (current !== run) return
            current = null
            run.alive = false // no more frames of this run reach the game
            // Under the lock, so it cannot land on a run started after this one.
            game.interrupt(why)
            hudFlow.update { it.copy(error = lostCameraText(why, inUse)) }
        }
        shutdown(run)
        val waitMs = (RETRY_MS shl failures.coerceAtMost(MAX_BACKOFF_STEPS))
        failures++
        // No frames come while waiting, so the screen is kept up to date from here.
        val untilNs = System.nanoTime() + waitMs * NS_PER_MS.toLong()
        while (wanted && current == null && !mayReopen(inUse, System.nanoTime(), untilNs)) {
            hudFlow.update { it.copy(error = lostCameraText(why, inUse)) } // which app is in use may change meanwhile
            refreshView()
            Thread.sleep(REFRESH_MS)
        }
        startIfWanted()
    }

    /** Publishes the game's state over the last picture: with the camera stopped, no new frame would show it. */
    fun refreshView() {
        viewFlow.update { v ->
            v?.let { LiveView(it.picture, emptyList(), it.uprightWidthPx, it.uprightHeightPx, it.mirrored, it.sequence, game.snapshot()) }
        }
    }

    /** Dev tool: runs a clip through the detector instead of the camera and writes its track log (see ClipRunner). */
    fun startClip(
        clip: java.io.File,
        colorSpace: dev.jtrack.core.detect.YuvColorSpace,
    ) {
        synchronized(lifecycle) {
            if (current != null || clipActive) return
            clipActive = true
        }
        Thread({
            try {
                ClipRunner(
                    appContext,
                    { viewFlow.value = it },
                    { camera -> hudFlow.update { it.copy(camera = camera) } },
                    game,
                    colorSpace,
                ).run(clip)
            } catch (t: Throwable) {
                Log.e(TAG, "clip failed", t)
                hudFlow.update { it.copy(error = t.toString()) }
            } finally {
                clipActive = false
            }
        }, "clip").start()
    }

    /** The pipeline is done for good (its owner is gone): stops it and frees the voice. */
    fun release() {
        stop()
        speech.shutdown()
    }

    fun stop() {
        val run =
            synchronized(lifecycle) {
                wanted = false
                current.also { current = null }
            } ?: return
        // Before the shutdown, which can take a while: the round ended when the app left.
        run.alive = false
        game.interrupt("the app left the screen")
        shutdown(run)
        refreshView()
    }

    private fun shutdown(run: Run) {
        run.alive = false
        run.detectSlot.close()
        run.previewSlot.close()
        run.camera?.stop()
        run.camera = null
        mainHandler.removeCallbacksAndMessages(null) // delayed hit and miss sounds of a screen that is gone
        finishRecording(run, release = true)
        run.threads.filter { it !== Thread.currentThread() }.forEach { runCatching { it.join(JOIN_MS) } }
        run.threads.clear()
    }

    private fun resetStats() {
        synchronized(stats) {
            captured = 0
            firstTsNs = -1
            detected = 0
            rounds = 0
            listOf(preMs, runMs, postMs, roundTripMs, previewMs).forEach { it.reset() }
            windowDetections = 0
            windowStartNs = System.nanoTime()
        }
        synchronized(cadence) { cadence.reset() }
    }

    /** Camera thread: copy the frame to whichever consumer wants it. */
    private fun onImage(
        run: Run,
        image: android.media.Image,
        timestampNs: Long = image.timestamp,
    ) {
        val nowNs = System.nanoTime()
        val source = run.camera ?: return
        if (source.info == null) return
        if (!run.alive) return
        run.lastFrameNs = nowNs
        failures = 0
        val rotation = source.uprightRotationDeg(displayRotationDeg)
        synchronized(stats) {
            captured++
            if (firstTsNs < 0) firstTsNs = timestampNs
            lastTsNs = timestampNs
        }
        game.onFrame(
            timestampNs,
            uprightWidth(image.width, image.height, rotation),
            uprightHeight(image.width, image.height, rotation),
            run.isAlive,
        )
        val prefs = game.options().prefs
        val rests = game.detectorMayRest()
        resting = rests
        val capMs = if (prefs.detectPerSec > 0) MS_PER_SEC / prefs.detectPerSec else 0.0
        val spacingMs = if (rests) maxOf(REST_SPACING_MS, capMs) else capMs
        val due =
            synchronized(cadence) {
                cadence.minSpacingMs = spacingMs
                cadence.onFrame(nowNs / NS_PER_MS, false)
            }
        if (due && run.detectSlot.offer(image, rotation, nowNs, timestampNs)) synchronized(cadence) { cadence.started() }
        val perSec = previewCap(prefs, rests)
        val pacer = run.previewPacer
        if (pacer.due(timestampNs, perSec) && run.previewSlot.offer(image, rotation, nowNs, timestampNs)) {
            pacer.taken(timestampNs, perSec)
        }
    }

    private fun detectLoop(
        run: Run,
        detector: Detector,
    ) {
        var failing = false
        detector.use {
            while (run.alive) {
                val frame = run.detectSlot.take(TAKE_TIMEOUT_MS) ?: continue
                try {
                    val result = detector.detect(frame)
                    val tripMs = (System.nanoTime() - frame.arrivedAtNs) / NS_PER_MS
                    synchronized(cadence) { cadence.recordRoundTrip(tripMs) }
                    synchronized(stats) {
                        detected++
                        windowDetections++
                        rounds++
                        preMs.add(result.preMs)
                        runMs.add(result.runMs)
                        postMs.add(result.postMs)
                        roundTripMs.add(tripMs)
                        boxCount = result.detections.size
                    }
                    latestDetections = result
                    game.onDetections(frame.sensorTimestampNs, result.detections)
                    if (failing) {
                        failing = false
                        hudFlow.update { it.copy(error = null) }
                    }
                } catch (t: Throwable) {
                    Log.e(TAG, "detection failed", t)
                    failing = true
                    hudFlow.update { it.copy(error = t.toString()) }
                } finally {
                    run.detectSlot.release()
                }
            }
        }
    }

    private fun previewLoop(run: Run) {
        val ring = arrayOfNulls<Bitmap>(RING)
        var argb = IntArray(0)
        var sequence = 0L
        while (run.alive) {
            val frame = run.previewSlot.take(TAKE_TIMEOUT_MS) ?: continue
            val startNs = System.nanoTime()
            try {
                val uw = uprightWidth(frame.yuv.widthPx, frame.yuv.heightPx, frame.rotationDeg)
                val uh = uprightHeight(frame.yuv.widthPx, frame.yuv.heightPx, frame.rotationDeg)
                val w = PREVIEW_WIDTH_PX
                val h = w * uh / uw
                if (argb.size != w * h) argb = IntArray(w * h)
                yuvToUprightArgb(frame.yuv, frame.rotationDeg, w, h, run.camera?.colorSpace ?: YuvColorSpace.BT601_FULL, argb)
                val slot = (sequence % RING).toInt()
                var bmp = ring[slot]
                if (bmp == null || bmp.width != w || bmp.height != h) {
                    bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    ring[slot] = bmp
                }
                bmp.setPixels(argb, 0, w, 0, 0, w, h)
                val convertMs = (System.nanoTime() - startNs) / 1e6
                synchronized(stats) {
                    previewMs.add(convertMs)
                    previewsShown++
                }
                val dets = latestDetections
                viewFlow.value =
                    LiveView(
                        bmp,
                        dets?.detections.orEmpty(),
                        uw,
                        uh,
                        (run.camera?.info?.isFront ?: true) && game.mirror,
                        sequence,
                        game.snapshot(),
                    )
                sequence++
            } finally {
                run.previewSlot.release()
            }
        }
    }

    private fun hudLoop(run: Run) {
        var lastLogNs = System.nanoTime()
        var shutterSent: Int? = null
        var temperature = temperatureText()
        var temperatureAtNs = System.nanoTime()
        val audio = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val calls = CallWatch()
        while (run.alive) {
            Thread.sleep(HUD_PERIOD_MS)
            if (cameraStalled(run.lastFrameNs, System.nanoTime())) {
                onCameraLost(run, "the camera stopped sending pictures")
                return
            }
            if (calls.started(audio.mode) && run.alive) game.interrupt("a call started")
            // The detector is made with its threads, so the camera starts again when they change: from the settings
            // sheet, by a reset, or because the saved prefs loaded after this run began.
            if (run.camera?.info != null && game.options().prefs.detectThreads != run.detectThreads) {
                Thread({ restartCamera() }, "camera-restart").start() // not from this thread, which the restart ends
                return
            }
            // The shutter setting reaches the camera from here: at the start, once the saved prefs load, and on a change.
            val camera = run.camera
            val shutter = game.options().prefs.shutter
            if (camera != null && camera.info != null && shutter != shutterSent) {
                camera.setShutter(shutterNs(shutter))
                shutterSent = shutter
            }
            val exposureText =
                (camera?.exposure?.text() ?: "-") +
                    (if (shutter != 0 && camera?.canSetShutter == false) " (this camera has no manual shutter)" else "")
            val nowNs = System.nanoTime()
            if (nowNs - temperatureAtNs >= TEMPERATURE_PERIOD_NS) {
                temperature = temperatureText()
                temperatureAtNs = nowNs
            }
            val shownTemperature = temperature
            val numbers: (HudState) -> HudState
            synchronized(stats) {
                val captureFps = if (captured > 1 && lastTsNs > firstTsNs) (captured - 1) / ((lastTsNs - firstTsNs) / 1e9) else 0.0
                val windowSec = (nowNs - windowStartNs) / 1e9
                val perSec = if (windowSec > 0) windowDetections / windowSec else 0.0
                windowDetections = 0
                windowStartNs = nowNs
                if (captured > FPS_WINDOW_FRAMES) {
                    // keep the capture fps a recent figure
                    captured = 1
                    firstTsNs = lastTsNs
                }
                val cadenceText =
                    synchronized(cadence) {
                        val why =
                            when {
                                resting -> " (resting)"
                                cadence.minSpacingMs > 0 -> " (capped)"
                                else -> ""
                            }
                        String.format(Locale.US, "every %d frames%s", cadence.everyFrames, why)
                    }
                val detectMs = String.format(Locale.US, "pre %.1f run %.1f post %.1f", preMs.value, runMs.value, postMs.value)
                val boxes = boxCount
                val thermal = thermalText()
                val warning = slowDetectorWarning(roundTripMs.value, rounds)
                // Applied with update, so an error set by another thread meanwhile is kept.
                numbers = {
                    it.copy(
                        captureFps = captureFps,
                        detectMs = detectMs,
                        cadence = cadenceText,
                        detectionsPerSec = perSec,
                        boxes = boxes,
                        thermal = thermal,
                        temperature = shownTemperature,
                        warning = warning,
                        exposure = exposureText,
                    )
                }
            }
            hudFlow.update(numbers)
            val state = hudFlow.value
            if (nowNs - lastLogNs > LOG_PERIOD_NS) {
                val (previewsPerSec, convertMs) =
                    synchronized(stats) {
                        val shown = previewsShown
                        previewsShown = 0
                        shown / ((nowNs - lastLogNs) / 1e9) to previewMs.value
                    }
                lastLogNs = nowNs
                Log.i(
                    TAG,
                    String.format(
                        Locale.US,
                        "capture %.1f fps | detect %.1f/s %s | %s | boxes %d | preview %.1f/s convert %.1f ms | thermal %s | %s",
                        state.captureFps,
                        state.detectionsPerSec,
                        state.cadence,
                        state.detectMs,
                        state.boxes,
                        previewsPerSec,
                        convertMs,
                        state.thermal,
                        "${capsText(run)} | ${state.temperature}",
                    ),
                )
            }
        }
    }

    /** For the log: the heat-test settings in use. */
    private fun capsText(run: Run): String {
        val prefs = game.options().prefs
        return "caps preview ${prefs.previewPerSec} detect ${prefs.detectPerSec} threads ${run.detectThreads}"
    }

    /** The battery's temperature and how near the phone is to throttling (1 is where it starts; Android 11 and up). */
    private fun temperatureText(): String {
        val battery = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val tenthsC = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        val headroom =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                (appContext.getSystemService(Context.POWER_SERVICE) as PowerManager).getThermalHeadroom(0)
            } else {
                Float.NaN
            }
        return String.format(Locale.US, "battery %.1f C headroom %.2f", tenthsC / 10.0, headroom)
    }

    private fun thermalText(): String {
        val pm = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return "n/a"
        return when (pm.currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE -> "none"
            PowerManager.THERMAL_STATUS_LIGHT -> "light"
            PowerManager.THERMAL_STATUS_MODERATE -> "moderate"
            PowerManager.THERMAL_STATUS_SEVERE -> "severe"
            else -> "critical"
        }
    }

    companion object {
        private const val TAG = "jtrak"

        private const val MODEL_SIZE_PX = 416

        /** The demo build's video, in the app's external files dir. */
        private const val DEMO_CLIP = "demo.mp4"
        private const val PREVIEW_WIDTH_PX = 640
        private const val RING = 3
        private const val EMA_ALPHA = 0.1
        private const val NS_PER_MS = 1e6

        /** Between detections while no balls move between rounds: 5 per second, enough to notice a throw. */
        private const val REST_SPACING_MS = 200.0
        private const val MS_PER_SEC = 1000.0

        /** Asked for the headroom more often, the system may answer NaN. */
        private const val TEMPERATURE_PERIOD_NS = 10_000_000_000L
        private const val TAKE_TIMEOUT_MS = 100L
        private const val JOIN_MS = 3000L

        /** The wait before a lost camera is tried again; doubles with each failure, to 32 s. */
        private const val RETRY_MS = 2000L
        private const val MAX_BACKOFF_STEPS = 4
        private const val REFRESH_MS = 100L
        private const val HUD_PERIOD_MS = 500L
        private const val LOG_PERIOD_NS = 5_000_000_000L
        private const val FPS_WINDOW_FRAMES = 600L
        private const val RECORD_FPS = 60
    }
}
