package dev.jtrack.app.detect

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.Log
import dev.jtrack.app.capture.CapturedFrame
import dev.jtrack.core.detect.Detection
import dev.jtrack.core.detect.Letterbox
import dev.jtrack.core.detect.PostprocessOptions
import dev.jtrack.core.detect.YuvColorSpace
import dev.jtrack.core.detect.YuvLetterboxer
import dev.jtrack.core.detect.computeLetterbox
import dev.jtrack.core.detect.postprocess
import dev.jtrack.core.detect.sampleYuvBoxColor
import dev.jtrack.core.detect.uprightHeight
import dev.jtrack.core.detect.uprightWidth
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** One detection's result and what each stage cost. */
class DetectionResult(
    /** Boxes in upright, unmirrored source pixels (like the web detector), best first, with their colors. */
    val detections: List<Detection>,
    val uprightWidthPx: Int,
    val uprightHeightPx: Int,
    val preMs: Double,
    val runMs: Double,
    val postMs: Double,
)

/**
 * The ball model in ONNX Runtime on the CPU. Call [detect] from one thread (the detector thread): it reuses its
 * buffers. Pre- and post-processing are the `core` ports of `src/detect/`, so the numbers mean what they do on the web.
 */
class OnnxDetector(
    context: Context,
    modelAsset: String,
    private val inputSizePx: Int,
    threads: Int = DEFAULT_THREADS,
    private val colorSpace: YuvColorSpace = YuvColorSpace.BT601_FULL,
    /** False keeps overlapping boxes of different classes (the labeler sorts out colors per box, as on the web). */
    mergeAcrossClasses: Boolean = true,
) : Detector {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val inputName: String
    private val inputBuffer: FloatBuffer =
        ByteBuffer
            .allocateDirect(3 * inputSizePx * inputSizePx * Float.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
    private val tensor: OnnxTensor
    private val chw = FloatArray(3 * inputSizePx * inputSizePx)
    private var letterbox: Letterbox? = null
    private var letterboxKey = 0L
    private var output = FloatArray(0)
    private val options = PostprocessOptions(mergeAcrossClasses = mergeAcrossClasses)
    private val letterboxer = YuvLetterboxer(colorSpace)

    init {
        // The manifest already leaves out the part that sends it (SPEC A-D7); this stops it being collected.
        runCatching { env.setTelemetry(false) }.onFailure { Log.w("jtrak", "telemetry not switched off", it) }
        val bytes = context.assets.open(modelAsset).use { it.readBytes() }
        val so = OrtSession.SessionOptions()
        so.setIntraOpNumThreads(threads)
        session = env.createSession(bytes, so)
        inputName = session.inputNames.first()
        tensor = OnnxTensor.createTensor(env, inputBuffer, longArrayOf(1, 3, inputSizePx.toLong(), inputSizePx.toLong()))
    }

    override fun detect(frame: CapturedFrame): DetectionResult {
        val t0 = System.nanoTime()
        val uw = uprightWidth(frame.yuv.widthPx, frame.yuv.heightPx, frame.rotationDeg)
        val uh = uprightHeight(frame.yuv.widthPx, frame.yuv.heightPx, frame.rotationDeg)
        val key = uw.toLong() shl Int.SIZE_BITS or uh.toLong()
        if (letterbox == null || key != letterboxKey) {
            letterbox = computeLetterbox(uw, uh, inputSizePx)
            letterboxKey = key
        }
        val lb = checkNotNull(letterbox)
        letterboxer.convert(frame.yuv, frame.rotationDeg, lb, chw)
        inputBuffer.rewind()
        inputBuffer.put(chw)
        inputBuffer.rewind()
        val t1 = System.nanoTime()
        val dims: IntArray
        session.run(mapOf(inputName to tensor)).use { result ->
            val out = result.get(0) as OnnxTensor
            val shape = out.info.shape
            dims = IntArray(shape.size) { shape[it].toInt() }
            val fb = out.floatBuffer
            fb.rewind()
            if (output.size != fb.remaining()) output = FloatArray(fb.remaining())
            fb.get(output)
        }
        val t2 = System.nanoTime()
        val boxes = postprocess(output, dims, lb, uw, uh, options)
        val colored = boxes.map { it.copy(color = sampleYuvBoxColor(frame.yuv, frame.rotationDeg, it.box, colorSpace)) }
        val t3 = System.nanoTime()
        return DetectionResult(colored, uw, uh, (t1 - t0) / NS_PER_MS, (t2 - t1) / NS_PER_MS, (t3 - t2) / NS_PER_MS)
    }

    override fun close() {
        runCatching { tensor.close() }
        runCatching { session.close() }
    }

    companion object {
        const val DEFAULT_THREADS = 4
        private const val NS_PER_MS = 1e6
    }
}
