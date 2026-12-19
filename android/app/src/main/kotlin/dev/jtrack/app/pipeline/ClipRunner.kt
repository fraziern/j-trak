package dev.jtrack.app.pipeline

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import dev.jtrack.app.capture.FrameSlot
import dev.jtrack.app.capture.VideoFileSource
import dev.jtrack.app.capture.VideoInfo
import dev.jtrack.app.detect.OnnxDetector
import dev.jtrack.core.detect.YuvColorSpace
import dev.jtrack.core.detect.yuvToUprightArgb
import dev.jtrack.core.track.TrackLogMeta
import java.io.File
import java.util.Locale

/**
 * Dev tool: plays a clip through the detector frame by frame (nothing dropped, like the web `--rate 0.25` runs) and
 * writes the web track log next to it, so `npm run eval:detections` scores the native detector on labeled clips.
 */
class ClipRunner(
    private val context: Context,
    private val publish: (LiveView) -> Unit,
    private val status: (String) -> Unit,
    private val game: LiveGame,
    private val colorSpace: YuvColorSpace = YuvColorSpace.BT601_FULL,
) {
    fun run(clip: File): File {
        game.reset()
        val slot = FrameSlot()
        var info = VideoInfo(0, 0, 0)
        var frames = 0
        var preMs = 0.0
        var runMs = 0.0
        var postMs = 0.0
        var boxes = 0
        var argb = IntArray(0)
        val startNs = System.nanoTime()
        OnnxDetector(context, "models/ball-416.onnx", MODEL_SIZE_PX, colorSpace = colorSpace).use { detector ->
            VideoFileSource(clip).run({ info = it }) { image, ptsUs, rotation ->
                check(slot.offer(image, rotation, System.nanoTime())) { "the slot was busy" }
                val frame = checkNotNull(slot.take(1))
                val result = detector.detect(frame)
                val tSec = ptsUs / US_PER_SEC
                val ns = ptsUs * NS_PER_US
                game.onFrame(ns, result.uprightWidthPx, result.uprightHeightPx)
                game.onDetections(ns, result.detections)
                if (frames % PREVIEW_EVERY == 0) {
                    val w = PREVIEW_WIDTH_PX
                    val h = w * result.uprightHeightPx / result.uprightWidthPx
                    if (argb.size != w * h) argb = IntArray(w * h)
                    yuvToUprightArgb(frame.yuv, rotation, w, h, colorSpace, argb)
                    val bmp = Bitmap.createBitmap(argb, w, h, Bitmap.Config.ARGB_8888)
                    publish(
                        LiveView(
                            bmp,
                            result.detections,
                            result.uprightWidthPx,
                            result.uprightHeightPx,
                            false,
                            frames.toLong(),
                            game.snapshot(),
                        ),
                    )
                    status("${clip.name} frame $frames t=${String.format(Locale.US, "%.2f", tSec)}s")
                }
                slot.release()
                frames++
                preMs += result.preMs
                runMs += result.runMs
                postMs += result.postMs
                boxes += result.detections.size
            }
        }
        val out = File(clip.parentFile, clip.nameWithoutExtension + ".log.json")
        val meta = trackLogMeta(clip.name, info.widthPx, info.heightPx)
        out.writeText(game.logJson(meta))
        val sec = (System.nanoTime() - startNs) / 1e9
        Log.i(
            TAG,
            String.format(
                Locale.US,
                "CLIP DONE %s: %d frames in %.1f s (%.1f fps), pre %.1f run %.1f post %.2f ms, %.2f boxes/frame -> %s",
                clip.name,
                frames,
                sec,
                frames / sec,
                preMs / frames,
                runMs / frames,
                postMs / frames,
                boxes.toDouble() / frames,
                out.name,
            ),
        )
        return out
    }

    private companion object {
        const val TAG = "jtrak"
        const val PREVIEW_WIDTH_PX = 640
        const val PREVIEW_EVERY = 4
        const val US_PER_SEC = 1e6
        const val NS_PER_US = 1000L
    }
}

private const val MODEL_SIZE_PX = 416

/** The track log's header for a run of the app's own detector (the CPU `ball-416` model). */
internal fun trackLogMeta(
    name: String,
    widthPx: Int,
    heightPx: Int,
) = TrackLogMeta(name, widthPx, heightPx, "android", "ball-416", MODEL_SIZE_PX, "android-cpu")
