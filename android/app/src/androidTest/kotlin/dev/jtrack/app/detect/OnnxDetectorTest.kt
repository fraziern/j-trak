package dev.jtrack.app.detect

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.jtrack.app.capture.CapturedFrame
import dev.jtrack.core.detect.Detection
import dev.jtrack.core.detect.YuvFrame
import dev.jtrack.core.detect.YuvPlane
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer

/** The packaged models load in the native ONNX Runtime library and run (with its telemetry component removed). */
@RunWith(AndroidJUnit4::class)
class OnnxDetectorTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun theDefaultModelRunsOnAnUprightFrame() = checkGrayFrame("models/ball-416.onnx", 416, 0, WIDTH_PX, HEIGHT_PX)

    @Test
    fun theFastModelRunsOnATurnedFrame() = checkGrayFrame("models/ball-320.onnx", 320, 90, HEIGHT_PX, WIDTH_PX)

    private fun checkGrayFrame(
        model: String,
        inputSizePx: Int,
        rotationDeg: Int,
        uprightWidthPx: Int,
        uprightHeightPx: Int,
    ) {
        OnnxDetector(context, model, inputSizePx).use { detector ->
            // Twice: the detector reuses its buffers.
            repeat(2) {
                val result = detector.detect(grayFrame(rotationDeg))
                assertEquals(uprightWidthPx, result.uprightWidthPx)
                assertEquals(uprightHeightPx, result.uprightHeightPx)
                assertEquals("an empty gray picture has no balls", emptyList<Detection>(), result.detections)
            }
        }
    }

    private fun grayFrame(rotationDeg: Int): CapturedFrame {
        fun plane(
            widthPx: Int,
            heightPx: Int,
        ) = YuvPlane(ByteBuffer.wrap(ByteArray(widthPx * heightPx) { GRAY }), widthPx, 1)
        val yuv =
            YuvFrame(
                WIDTH_PX,
                HEIGHT_PX,
                plane(WIDTH_PX, HEIGHT_PX),
                plane(WIDTH_PX / 2, HEIGHT_PX / 2),
                plane(WIDTH_PX / 2, HEIGHT_PX / 2),
            )
        return CapturedFrame(yuv, sensorTimestampNs = 0L, rotationDeg = rotationDeg, arrivedAtNs = 0L)
    }

    private companion object {
        const val WIDTH_PX = 1280
        const val HEIGHT_PX = 720
        const val GRAY = 128.toByte()
    }
}
