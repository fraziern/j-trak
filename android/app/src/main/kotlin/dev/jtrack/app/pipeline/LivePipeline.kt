package dev.jtrack.app.pipeline

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.util.Log
import dev.jtrack.app.audio.Haptics
import dev.jtrack.app.audio.Speech
import dev.jtrack.app.audio.Tones
import dev.jtrack.app.capture.Camera2Source
import dev.jtrack.app.capture.FrameSlot
import dev.jtrack.app.data.ImportResult
import dev.jtrack.app.data.RoundDatabase
import dev.jtrack.app.data.RoundRepository
import dev.jtrack.app.data.stillUrl
import dev.jtrack.app.detect.DetectionResult
import dev.jtrack.app.detect.Detector
import dev.jtrack.app.detect.OnnxDetector
import dev.jtrack.core.detect.Cadence
import dev.jtrack.core.detect.Detection
import dev.jtrack.core.detect.slowDetectorWarning
import dev.jtrack.core.detect.uprightHeight
import dev.jtrack.core.detect.uprightRotationDeg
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
    private val speech = Speech(appContext)
    val game =
        LiveGame().also {
            it.sounds = Tones()
            it.speech = speech
            it.haptics = Haptics(appContext)
            it.onRoundLog = ::saveRoundLog
            it.onRoundBegan = ::takeStill
            it.onRoundFinished = ::saveRound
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
                    val bytes = appContext.contentResolver.openInputStream(uri)?.use { readUpTo(it, MAX_IMPORT_BYTES + 1) }
                    when {
                        bytes == null -> "Import failed: the file cannot be read"
                        bytes.size > MAX_IMPORT_BYTES -> "Import failed: the file is over ${MAX_IMPORT_BYTES / BYTES_PER_MB} MB"
                        else -> importResultText(history.import(String(bytes, Charsets.UTF_8)))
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

    /** At most [limit] bytes of [input] (one more than the limit means it was longer). */
    private fun readUpTo(
        input: java.io.InputStream,
        limit: Int,
    ): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER_BYTES)
        while (out.size() < limit) {
            val n = input.read(buffer, 0, minOf(buffer.size, limit - out.size()))
            if (n < 0) break
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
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

    private fun saveRoundLog(json: String) {
        savedRoundFlow.value = null
        saver.execute {
            val dir = File(appContext.getExternalFilesDir(null), "rounds").also { it.mkdirs() }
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

        @Volatile var camera: Camera2Source? = null
        val threads = ArrayList<Thread>()

        @Volatile var alive = true
    }

    private val lifecycle = Any()

    @Volatile private var current: Run? = null

    /** The screen wants the camera (between [start] and [stop]); a lost camera is then opened again. */
    @Volatile private var wanted = false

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
        var opening: Camera2Source? = null
        try {
            val detector = OnnxDetector(appContext, "models/ball-416.onnx", MODEL_SIZE_PX)
            val source =
                synchronized(lifecycle) {
                    if (!run.alive) {
                        // stop() came while the model loaded
                        detector.close()
                        return
                    }
                    Camera2Source(appContext, { onCameraLost(run, it) }) { onImage(run, it) }.also {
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
            failures = 0
            hudFlow.update {
                it.copy(
                    camera = "${info.cameraId} ${info.facing} ${info.widthPx}x${info.heightPx} ${info.fpsRange} ts ${info.timestampSource}",
                    error = null, // the last camera's
                )
            }
        } catch (t: Throwable) {
            opening?.stop()
            if (!run.alive) return // stopped while it opened: not an error
            Log.e(TAG, "start failed", t)
            cameraGone(run, "the camera or detector did not start (${t.message})")
        }
    }

    /** The camera stopped by itself: another app took it, or it failed (camera thread). */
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
            // Under the lock, so it cannot land on a run started after this one.
            game.interrupt(why)
            hudFlow.update { it.copy(error = "$why; trying again") }
        }
        shutdown(run)
        val waitMs = (RETRY_MS shl failures.coerceAtMost(MAX_BACKOFF_STEPS))
        failures++
        // No frames come while waiting, so the screen is kept up to date from here.
        val untilNs = System.nanoTime() + waitMs * NS_PER_MS.toLong()
        while (wanted && current == null && System.nanoTime() < untilNs) {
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
        shutdown(run)
        game.interrupt("the app left the screen")
        refreshView()
    }

    private fun shutdown(run: Run) {
        run.alive = false
        run.detectSlot.close()
        run.previewSlot.close()
        run.camera?.stop()
        run.camera = null
        run.threads.filter { it !== Thread.currentThread() }.forEach { runCatching { it.join(JOIN_MS) } }
        run.threads.clear()
    }

    private fun resetStats() {
        synchronized(stats) {
            captured = 0
            firstTsNs = -1
            detected = 0
            rounds = 0
            listOf(preMs, runMs, postMs, roundTripMs).forEach { it.reset() }
            windowDetections = 0
            windowStartNs = System.nanoTime()
        }
        synchronized(cadence) { cadence.reset() }
    }

    /** Camera thread: copy the frame to whichever consumer wants it. */
    private fun onImage(
        run: Run,
        image: android.media.Image,
    ) {
        val nowNs = System.nanoTime()
        val info = run.camera?.info ?: return
        val rotation = uprightRotationDeg(info.sensorOrientationDeg, displayRotationDeg, info.isFront)
        synchronized(stats) {
            captured++
            if (firstTsNs < 0) firstTsNs = image.timestamp
            lastTsNs = image.timestamp
        }
        game.onFrame(
            image.timestamp,
            uprightWidth(image.width, image.height, rotation),
            uprightHeight(image.width, image.height, rotation),
        )
        val due = synchronized(cadence) { cadence.onFrame(nowNs / NS_PER_MS, false) }
        if (due && run.detectSlot.offer(image, rotation, nowNs)) synchronized(cadence) { cadence.started() }
        run.previewSlot.offer(image, rotation, nowNs)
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
            try {
                val uw = uprightWidth(frame.yuv.widthPx, frame.yuv.heightPx, frame.rotationDeg)
                val uh = uprightHeight(frame.yuv.widthPx, frame.yuv.heightPx, frame.rotationDeg)
                val w = PREVIEW_WIDTH_PX
                val h = w * uh / uw
                if (argb.size != w * h) argb = IntArray(w * h)
                yuvToUprightArgb(frame.yuv, frame.rotationDeg, w, h, out = argb)
                val slot = (sequence % RING).toInt()
                var bmp = ring[slot]
                if (bmp == null || bmp.width != w || bmp.height != h) {
                    bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    ring[slot] = bmp
                }
                bmp.setPixels(argb, 0, w, 0, 0, w, h)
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
            // The preview needs no more than the display rate
            Thread.sleep(PREVIEW_PAUSE_MS)
        }
    }

    private fun hudLoop(run: Run) {
        var lastLogNs = System.nanoTime()
        while (run.alive) {
            Thread.sleep(HUD_PERIOD_MS)
            val nowNs = System.nanoTime()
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
                val cadenceText = synchronized(cadence) { String.format(Locale.US, "every %d frames", cadence.everyFrames) }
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
                        warning = warning,
                    )
                }
            }
            hudFlow.update(numbers)
            val state = hudFlow.value
            if (nowNs - lastLogNs > LOG_PERIOD_NS) {
                lastLogNs = nowNs
                Log.i(
                    TAG,
                    String.format(
                        Locale.US,
                        "capture %.1f fps | detect %.1f/s %s | %s | boxes %d | thermal %s",
                        state.captureFps,
                        state.detectionsPerSec,
                        state.cadence,
                        state.detectMs,
                        state.boxes,
                        state.thermal,
                    ),
                )
            }
        }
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
        private const val BYTES_PER_MB = 1024 * 1024
        private const val BUFFER_BYTES = 64 * 1024

        /** The biggest export file imported: it is read whole, as text, then parsed. */
        private const val MAX_IMPORT_BYTES = 64 * BYTES_PER_MB
        private const val MODEL_SIZE_PX = 416
        private const val PREVIEW_WIDTH_PX = 640
        private const val PREVIEW_PAUSE_MS = 8L
        private const val RING = 3
        private const val EMA_ALPHA = 0.1
        private const val NS_PER_MS = 1e6
        private const val TAKE_TIMEOUT_MS = 100L
        private const val JOIN_MS = 3000L

        /** The wait before a lost camera is tried again; doubles with each failure, to 32 s. */
        private const val RETRY_MS = 2000L
        private const val MAX_BACKOFF_STEPS = 4
        private const val REFRESH_MS = 100L
        private const val HUD_PERIOD_MS = 500L
        private const val LOG_PERIOD_NS = 5_000_000_000L
        private const val FPS_WINDOW_FRAMES = 600L
    }
}
