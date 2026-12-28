package dev.jtrack.app.capture

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Range
import android.view.Surface
import dev.jtrack.core.detect.YuvColorSpace
import dev.jtrack.core.detect.uprightRotationDeg
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/** What the camera was set up with, for the HUD. */
data class CameraInfo(
    val cameraId: String,
    val facing: String,
    val widthPx: Int,
    val heightPx: Int,
    /** The target frame rate range asked for; the measured rate is on the HUD. */
    val fpsRange: String,
    val sensorOrientationDeg: Int,
    val isFront: Boolean,
    /** Where the frame timestamps come from: "realtime" (same clock as SystemClock.elapsedRealtimeNanos) or "unknown". */
    val timestampSource: String,
)

/**
 * The front camera through Camera2: 1280x720 YUV at a fixed 60 fps target range (falling back to 30 fps where the
 * device lists no 60), because Chrome only gets 30 fps from this phone (web SPEC 9.2). Images arrive on the
 * camera thread through [onImage]; the callback must copy what it needs and not keep the image. [onLost] is called
 * (camera thread) with the reason when a streaming camera stops by itself. Use each instance for one start and stop.
 */
class Camera2Source(
    private val context: Context,
    private val onLost: (String) -> Unit,
    /** A second output (a [FrameRecorder]'s), made part of the session but only fed during [setRecording]. */
    private val recordSurface: Surface? = null,
    private val onImage: (Image) -> Unit,
) : FrameSource {
    private var thread: HandlerThread? = null
    private var camera: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var handler: Handler? = null
    private var fpsRange: Range<Int>? = null

    @Volatile private var recordOn = false

    /** The sensor's ISO range, when the app may set the exposure itself (manual sensor control); else null. */
    private var isoRange: Range<Int>? = null
    private var exposureRange: Range<Long>? = null

    /** The fixed exposure time wanted, or null for auto exposure (set by [setShutter]). */
    @Volatile private var wantedShutterNs: Long? = null

    /** The exposure and ISO in use now, null while auto exposure is still settling for a fixed shutter. */
    @Volatile private var appliedShutter: Exposure? = null

    /** The last auto exposure result, what a fixed shutter's ISO is matched to; and how many in a row. */
    private var lastAuto: Exposure? = null
    private var autoFrames = 0

    /** The exposure of the latest frame, for the HUD and the round log. */
    @Volatile
    override var exposure: Exposure? = null
        private set

    /** The app may set the shutter (the camera offers manual sensor control). */
    override val canSetShutter: Boolean get() = isoRange != null

    /** The session took [recordSurface] (some cameras cannot stream two outputs at once). */
    @Volatile
    override var canRecord = false
        private set

    override val colorSpace = YuvColorSpace.BT601_FULL

    override fun uprightRotationDeg(displayRotationDeg: Int): Int =
        info?.let { uprightRotationDeg(it.sensorOrientationDeg, displayRotationDeg, it.isFront) } ?: 0

    private val lock = Any()
    private var opening = false
    private var streaming = false
    private var stopped = false

    /** Why the camera closed by itself, if it did. */
    @Volatile private var closedWhy: String? = null

    /** The camera closed by itself, with [why]: while opening, [start] reports it; after that, [onLost] does. */
    private fun lost(
        device: CameraDevice,
        why: String,
    ) {
        closedWhy = why
        val tell =
            synchronized(lock) {
                if (camera === device) camera = null
                (streaming && !stopped).also { streaming = false }
            }
        Log.w(TAG, why)
        device.close()
        if (tell) onLost(why)
    }

    @Volatile
    override var info: CameraInfo? = null
        private set

    /** Opens the camera and starts streaming. Blocks (up to a few seconds), so call it off the main thread. */
    override fun start() {
        synchronized(lock) {
            check(!stopped) { "stopped before it started" }
            opening = true
        }
        try {
            open()
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            // Whatever failed next, the camera closing is the reason to show.
            throw closedWhy?.let { CameraClosedException(it, e) } ?: e
        } finally {
            val late =
                synchronized(lock) {
                    opening = false
                    stopped
                }
            if (late) stop() // stop() came while the camera opened: it left the rest to us
        }
    }

    @SuppressLint("MissingPermission")
    private fun open() {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = pickFront(manager)
        val chars = manager.getCameraCharacteristics(id)
        val fps = pickFpsRange(chars)
        val t = HandlerThread("camera").also { it.start() }
        thread = t
        val handler = Handler(t.looper)
        this.handler = handler
        fpsRange = fps
        val manual =
            chars
                .get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
                ?.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR) == true
        isoRange = if (manual) chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE) else null
        exposureRange = if (manual) chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE) else null
        val imageReader = ImageReader.newInstance(WIDTH_PX, HEIGHT_PX, ImageFormat.YUV_420_888, READER_IMAGES)
        reader = imageReader
        imageReader.setOnImageAvailableListener({ r ->
            val image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                onImage(image)
            } finally {
                image.close()
            }
        }, handler)
        val opened = Semaphore(0)
        manager.openCamera(
            id,
            object : CameraDevice.StateCallback() {
                override fun onOpened(device: CameraDevice) {
                    synchronized(lock) { if (stopped) device.close() else camera = device }
                    opened.release()
                }

                override fun onDisconnected(device: CameraDevice) {
                    lost(device, "another app took the camera")
                    opened.release()
                }

                override fun onError(
                    device: CameraDevice,
                    error: Int,
                ) {
                    lost(device, cameraErrorText(error))
                    opened.release()
                }
            },
            handler,
        )
        check(opened.tryAcquire(OPEN_TIMEOUT_S, TimeUnit.SECONDS) && camera != null) { "the camera did not open" }
        val device = checkNotNull(camera)
        val extra = recordSurface
        if (extra != null) {
            canRecord = configure(device, listOf(imageReader.surface, extra), handler)
            if (!canRecord) Log.w(TAG, "the camera cannot also record; recording is off")
        }
        if (session == null) {
            check(configure(device, listOf(imageReader.surface), handler)) { "the camera session did not start" }
        }
        repeat(false)
        val sensor = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
        val source =
            when (chars.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE)) {
                CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME -> "realtime"
                else -> "unknown"
            }
        synchronized(lock) {
            check(!stopped && camera != null) { "the camera closed while it started" }
            streaming = true
        }
        info = CameraInfo(id, "front", WIDTH_PX, HEIGHT_PX, "[${fps.lower} ${fps.upper}]", sensor, true, source)
        Log.i(TAG, "camera $id streaming ${WIDTH_PX}x$HEIGHT_PX @ $fps, sensor orientation $sensor, timestamps $source")
    }

    /** Makes a capture session with [outputs]; false if it failed or timed out. */
    private fun configure(
        device: CameraDevice,
        outputs: List<Surface>,
        handler: Handler,
    ): Boolean {
        val configured = Semaphore(0)
        device.createCaptureSession(
            outputs,
            object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    session = s
                    configured.release()
                }

                override fun onConfigureFailed(s: CameraCaptureSession) {
                    Log.w(TAG, "camera session configure failed (${outputs.size} outputs)")
                    configured.release()
                }
            },
            handler,
        )
        return configured.tryAcquire(OPEN_TIMEOUT_S, TimeUnit.SECONDS) && session != null
    }

    /**
     * The repeating request: the detector's reader, and [recordSurface] too when [record]; auto exposure, or
     * [appliedShutter] with auto exposure off.
     */
    private fun repeat(record: Boolean) {
        recordOn = record
        val device = checkNotNull(camera)
        val request = device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
        request.addTarget(checkNotNull(reader).surface)
        if (record) request.addTarget(checkNotNull(recordSurface))
        request.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fpsRange)
        val fixed = appliedShutter
        if (fixed != null) {
            request.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            request.set(CaptureRequest.SENSOR_EXPOSURE_TIME, fixed.exposureNs)
            request.set(CaptureRequest.SENSOR_SENSITIVITY, fixed.iso)
            request.set(CaptureRequest.SENSOR_FRAME_DURATION, NS_PER_SEC / (fpsRange?.upper ?: FPS_HIGH))
        }
        checkNotNull(session).setRepeatingRequest(request.build(), results, handler)
    }

    /** Camera thread: keeps [exposure] current, and fixes the shutter once auto exposure has settled. */
    private val results =
        object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(
                s: CameraCaptureSession,
                request: CaptureRequest,
                result: TotalCaptureResult,
            ) {
                val ns = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: return
                val iso = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: return
                val auto = result.get(CaptureResult.CONTROL_AE_MODE) != CaptureResult.CONTROL_AE_MODE_OFF
                exposure = Exposure(ns, iso, auto)
                if (!auto) return
                lastAuto = Exposure(ns, iso, true)
                autoFrames++
                val wanted = wantedShutterNs ?: return
                if (appliedShutter == null && autoFrames >= AE_SETTLE_FRAMES) applyShutter(wanted)
            }
        }

    /** Fixes the exposure at [ns] with the ISO matched to the last auto exposure (camera thread or under [lock]). */
    private fun applyShutter(ns: Long) {
        val auto = lastAuto ?: return
        val isos = isoRange ?: return
        val clampedNs = exposureRange?.clamp(ns) ?: ns
        appliedShutter = Exposure(clampedNs, matchedIso(auto.exposureNs, auto.iso, clampedNs, isos.lower, isos.upper), false)
        synchronized(lock) {
            if (streaming || opening) runCatching { repeat(recordOn) }.onFailure { Log.w(TAG, "shutter not set", it) }
        }
        Log.i(TAG, "shutter fixed: ${appliedShutter?.text()} (auto was ${auto.text()})")
    }

    /**
     * Sets a fixed exposure time ([ns]) or auto exposure (null). The fixed shutter's ISO keeps the brightness auto
     * exposure had just before (re-measured each time it is set); ignored if the camera has no manual control.
     */
    override fun setShutter(ns: Long?) {
        val h = handler ?: return
        h.post {
            wantedShutterNs = ns
            if (!canSetShutter) return@post
            if (ns == null) {
                if (appliedShutter != null) {
                    appliedShutter = null
                    autoFrames = 0
                    synchronized(lock) { if (streaming) runCatching { repeat(recordOn) } }
                }
            } else if (appliedShutter != null) {
                // Back to auto for a moment so the ISO is matched to the light now.
                appliedShutter = null
                autoFrames = 0
                synchronized(lock) { if (streaming) runCatching { repeat(recordOn) } }
            } else if (autoFrames >= AE_SETTLE_FRAMES) {
                applyShutter(ns)
            }
        }
    }

    /** Starts or stops feeding [recordSurface]; false (nothing changed) if the camera cannot or is not streaming. */
    override fun setRecording(on: Boolean): Boolean {
        synchronized(lock) {
            if (!streaming || !canRecord) return false
            return runCatching { repeat(on) }.onFailure { Log.w(TAG, "recording switch failed", it) }.isSuccess
        }
    }

    override fun stop() {
        synchronized(lock) {
            stopped = true
            streaming = false
            if (opening) return // its thread must live to get (and close) the camera; start() finishes the stop
        }
        runCatching { session?.close() }
        runCatching { camera?.close() }
        runCatching { reader?.close() }
        session = null
        camera = null
        reader = null
        handler = null
        thread?.quitSafely()
        thread = null
    }

    private fun pickFront(manager: CameraManager): String {
        for (id in manager.cameraIdList) {
            val facing = manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING)
            if (facing == CameraCharacteristics.LENS_FACING_FRONT) return id
        }
        error("this device has no front camera")
    }

    /** [60 60] if the device lists it, else [30 30], else the listed range with the highest top end. */
    private fun pickFpsRange(chars: CameraCharacteristics): Range<Int> {
        val ranges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES).orEmpty().toList()
        return ranges.firstOrNull { it.lower == FPS_HIGH && it.upper == FPS_HIGH }
            ?: ranges.firstOrNull { it.lower == FPS_LOW && it.upper == FPS_LOW }
            ?: ranges.maxByOrNull { it.upper * RANGE_WEIGHT + it.lower }
            ?: Range(FPS_LOW, FPS_LOW)
    }

    companion object {
        private const val TAG = "jtrak"
        const val WIDTH_PX = 1280
        const val HEIGHT_PX = 720
        private const val READER_IMAGES = 5
        private const val OPEN_TIMEOUT_S = 5L
        private const val FPS_HIGH = 60
        private const val FPS_LOW = 30
        private const val RANGE_WEIGHT = 1000
        private const val NS_PER_SEC = 1_000_000_000L

        /** Auto exposure results before a fixed shutter takes over (about half a second at 60 fps). */
        private const val AE_SETTLE_FRAMES = 30
    }
}
