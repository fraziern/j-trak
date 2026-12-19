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
)

/**
 * The front camera through Camera2: 1280x720 YUV at a fixed 60 fps target range (falling back to 30 fps where the
 * device lists no 60), because Chrome only gets 30 fps from this phone (web SPEC 9.2). Images arrive on the
 * camera thread through [onImage]; the callback must copy what it needs and not keep the image.
 */
class Camera2Source(
    private val context: Context,
    private val onImage: (Image) -> Unit,
) {
    private var thread: HandlerThread? = null
    private var camera: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null

    var info: CameraInfo? = null
        private set

    /** Opens the camera and starts streaming. Blocks (up to a few seconds), so call it off the main thread. */
    @SuppressLint("MissingPermission")
    fun start() {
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
                    camera = device
                    opened.release()
                }

                override fun onDisconnected(device: CameraDevice) {
                    device.close()
                    opened.release()
                }

                override fun onError(
                    device: CameraDevice,
                    error: Int,
                ) {
                    Log.w(TAG, "camera error $error")
                    device.close()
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
        info = CameraInfo(id, "front", WIDTH_PX, HEIGHT_PX, "[${fps.lower} ${fps.upper}]", sensor, true)
        Log.i(TAG, "camera $id streaming ${WIDTH_PX}x$HEIGHT_PX @ $fps, sensor orientation $sensor")
    }

    fun stop() {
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

        /**
         * Clockwise degrees that turn a sensor frame upright, from the sensor orientation and the display's
         * rotation (0, 90, 180 or 270): front camera (sensor + display), back camera (sensor - display).
         */
        fun uprightRotationDeg(
            sensorOrientationDeg: Int,
            displayRotationDeg: Int,
            isFront: Boolean,
        ): Int =
            if (isFront) {
                (sensorOrientationDeg + displayRotationDeg) % FULL_TURN
            } else {
                (sensorOrientationDeg - displayRotationDeg + FULL_TURN) % FULL_TURN
            }

        private const val FULL_TURN = 360
    }
}
