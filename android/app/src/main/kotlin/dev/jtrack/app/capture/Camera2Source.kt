package dev.jtrack.app.capture

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Range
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
    private val onImage: (Image) -> Unit,
) {
    private var thread: HandlerThread? = null
    private var camera: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null

    private val lock = Any()
    private var opening = false
    private var streaming = false
    private var stopped = false

    /** The camera closed by itself, with [why]: while opening, [start] reports it; after that, [onLost] does. */
    private fun lost(
        device: CameraDevice,
        why: String,
    ) {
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
    var info: CameraInfo? = null
        private set

    /** Opens the camera and starts streaming. Blocks (up to a few seconds), so call it off the main thread. */
    fun start() {
        synchronized(lock) {
            check(!stopped) { "stopped before it started" }
            opening = true
        }
        try {
            open()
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
                    lost(device, "camera error $error")
                    opened.release()
                }
            },
            handler,
        )
        check(opened.tryAcquire(OPEN_TIMEOUT_S, TimeUnit.SECONDS) && camera != null) { "the camera did not open" }
        val device = checkNotNull(camera)
        val configured = Semaphore(0)
        device.createCaptureSession(
            listOf(imageReader.surface),
            object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    session = s
                    configured.release()
                }

                override fun onConfigureFailed(s: CameraCaptureSession) {
                    Log.w(TAG, "camera session configure failed")
                    configured.release()
                }
            },
            handler,
        )
        check(configured.tryAcquire(OPEN_TIMEOUT_S, TimeUnit.SECONDS) && session != null) {
            "the camera session did not start"
        }
        val request = device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
        request.addTarget(imageReader.surface)
        request.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fps)
        checkNotNull(session).setRepeatingRequest(request.build(), null, handler)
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

    fun stop() {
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
    }
}
