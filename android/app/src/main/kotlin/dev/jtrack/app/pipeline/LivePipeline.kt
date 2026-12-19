package dev.jtrack.app.pipeline

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.PowerManager
import android.util.Log
import dev.jtrack.app.capture.Camera2Source
import dev.jtrack.app.capture.FrameSlot
import dev.jtrack.app.detect.DetectionResult
import dev.jtrack.app.detect.OnnxDetector
import dev.jtrack.core.detect.Cadence
import dev.jtrack.core.detect.Detection
import dev.jtrack.core.detect.slowDetectorWarning
import dev.jtrack.core.detect.uprightHeight
import dev.jtrack.core.detect.uprightWidth
import dev.jtrack.core.detect.yuvToUprightArgb
import dev.jtrack.core.util.Ema
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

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

/** What the live screen draws: the latest upright picture and the latest detections (upright source pixels). */
class LiveView(
    val picture: Bitmap,
    val detections: List<Detection>,
    val uprightWidthPx: Int,
    val uprightHeightPx: Int,
    val mirrored: Boolean,
    val sequence: Long,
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
    private val detectSlot = FrameSlot()
    private val previewSlot = FrameSlot()
    private var camera: Camera2Source? = null
    private var detectorThread: Thread? = null
    private var previewThread: Thread? = null
    private var hudThread: Thread? = null

    @Volatile private var running = false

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

    /** Starts the camera, detector and preview threads. Safe to call again after [stop]. */
    fun start() {
        if (running) return
        running = true
        resetStats()
        Thread({ startBlocking() }, "pipeline-start").start()
    }

    private fun startBlocking() {
        try {
            val detector = OnnxDetector(appContext, "models/ball-416.onnx", MODEL_SIZE_PX)
            val source = Camera2Source(appContext, ::onImage)
            camera = source
            detectorThread = Thread({ detectLoop(detector) }, "detect").also { it.start() }
            previewThread = Thread({ previewLoop() }, "preview").also { it.start() }
            hudThread = Thread({ hudLoop() }, "hud").also { it.start() }
            source.start()
            val info = checkNotNull(source.info)
            hudFlow.value = hudFlow.value.copy(camera = "${info.cameraId} ${info.facing} ${info.widthPx}x${info.heightPx} ${info.fpsRange}")
        } catch (t: Throwable) {
            Log.e(TAG, "start failed", t)
            hudFlow.value = hudFlow.value.copy(error = t.toString())
            stop()
        }
    }

    /** Dev tool: runs a clip through the detector instead of the camera and writes its track log (see ClipRunner). */
    fun startClip(
        clip: java.io.File,
        colorSpace: dev.jtrack.core.detect.YuvColorSpace,
    ) {
        if (running) return
        running = true
        Thread({
            try {
                ClipRunner(appContext, { viewFlow.value = it }, { hudFlow.value = hudFlow.value.copy(camera = it) }, colorSpace).run(clip)
            } catch (t: Throwable) {
                Log.e(TAG, "clip failed", t)
                hudFlow.value = hudFlow.value.copy(error = t.toString())
            } finally {
                running = false
            }
        }, "clip").start()
    }

    fun stop() {
        running = false
        detectSlot.close()
        previewSlot.close()
        camera?.stop()
        camera = null
        listOf(detectorThread, previewThread, hudThread).forEach { runCatching { it?.join(JOIN_MS) } }
        detectorThread = null
        previewThread = null
        hudThread = null
        detectSlot.reopen()
        previewSlot.reopen()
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
    private fun onImage(image: android.media.Image) {
        val nowNs = System.nanoTime()
        val info = camera?.info ?: return
        val rotation = Camera2Source.uprightRotationDeg(info.sensorOrientationDeg, displayRotationDeg, info.isFront)
        synchronized(stats) {
            captured++
            if (firstTsNs < 0) firstTsNs = image.timestamp
            lastTsNs = image.timestamp
        }
        val due = synchronized(cadence) { cadence.onFrame(nowNs / NS_PER_MS, false) }
        if (due && detectSlot.offer(image, rotation, nowNs)) synchronized(cadence) { cadence.started() }
        previewSlot.offer(image, rotation, nowNs)
    }

    private fun detectLoop(detector: OnnxDetector) {
        detector.use {
            while (running) {
                val frame = detectSlot.take(TAKE_TIMEOUT_MS) ?: continue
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
                } catch (t: Throwable) {
                    Log.e(TAG, "detection failed", t)
                    hudFlow.value = hudFlow.value.copy(error = t.toString())
                } finally {
                    detectSlot.release()
                }
            }
        }
    }

    private fun previewLoop() {
        val ring = arrayOfNulls<Bitmap>(RING)
        var argb = IntArray(0)
        var sequence = 0L
        while (running) {
            val frame = previewSlot.take(TAKE_TIMEOUT_MS) ?: continue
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
                viewFlow.value = LiveView(bmp, dets?.detections.orEmpty(), uw, uh, camera?.info?.isFront ?: true, sequence)
                sequence++
            } finally {
                previewSlot.release()
            }
            // The preview needs no more than the display rate
            Thread.sleep(PREVIEW_PAUSE_MS)
        }
    }

    private fun hudLoop() {
        var lastLogNs = System.nanoTime()
        while (running) {
            Thread.sleep(HUD_PERIOD_MS)
            val nowNs = System.nanoTime()
            val state: HudState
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
                state =
                    hudFlow.value.copy(
                        captureFps = captureFps,
                        detectMs = String.format(Locale.US, "pre %.1f run %.1f post %.1f", preMs.value, runMs.value, postMs.value),
                        cadence = cadenceText,
                        detectionsPerSec = perSec,
                        boxes = boxCount,
                        thermal = thermalText(),
                        warning = slowDetectorWarning(roundTripMs.value, rounds),
                    )
            }
            hudFlow.value = state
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
        private const val MODEL_SIZE_PX = 416
        private const val PREVIEW_WIDTH_PX = 640
        private const val PREVIEW_PAUSE_MS = 8L
        private const val RING = 3
        private const val EMA_ALPHA = 0.1
        private const val NS_PER_MS = 1e6
        private const val TAKE_TIMEOUT_MS = 100L
        private const val JOIN_MS = 3000L
        private const val HUD_PERIOD_MS = 500L
        private const val LOG_PERIOD_NS = 5_000_000_000L
        private const val FPS_WINDOW_FRAMES = 600L
    }
}
