package dev.jtrack.app.labeler

import android.graphics.Bitmap
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import dev.jtrack.core.detect.YuvColorSpace
import dev.jtrack.core.detect.YuvFrame
import dev.jtrack.core.detect.YuvPlane
import dev.jtrack.core.detect.uprightHeight
import dev.jtrack.core.detect.uprightWidth
import dev.jtrack.core.detect.yuvToUprightArgb
import dev.jtrack.core.labeler.frameTimesFromMoov
import dev.jtrack.core.labeler.readMoov
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.roundToLong

/** One decoded frame: its index in [VideoFrames.times], its time, and its pixels (never changed after decoding). */
class DecodedFrame(
    val index: Int,
    val tSec: Double,
    val yuv: YuvFrame,
    val rotationDeg: Int,
)

/**
 * Random access to a video's frames for the labelers. Frame times come from the file's sample tables
 * ([frameTimesFromMoov]), exactly as the web labelers stamp them; the pixels come from MediaCodec. A frame is decoded
 * from the sync frame before it, and the frames just before the one asked for are kept, so stepping back is instant
 * and stepping forward continues the open decoder. Not thread safe: call [frame] from one thread.
 */
class VideoFrames(
    val file: File,
) : Closeable {
    /**
     * Presentation times of every frame, seconds, ascending, in whole microseconds as the browser reports them (the
     * web labelers' rVFC mediaTime), so a frame's tSec is the same number in files from either labeler.
     */
    val times: List<Double>
    val uprightWidthPx: Int
    val uprightHeightPx: Int
    val rotationDeg: Int
    val colorSpace: YuvColorSpace

    private val extractor = MediaExtractor()
    private val decoder: MediaCodec
    private val cache = LinkedHashMap<Int, DecodedFrame>(MAX_CACHE_FRAMES, LOAD_FACTOR, true)

    /** Frames kept: up to [MAX_CACHE_FRAMES], fewer for big videos so the cache stays near [CACHE_BYTES]. */
    private var cacheFrames = MAX_CACHE_FRAMES
    private var keepBehind = MAX_CACHE_FRAMES * KEEP_BEHIND_SHARE / 100

    /** Index of the frame the decoder outputs next, or -1 when it must seek first. */
    private var nextIndex = -1
    private var inputDone = false

    /** The decoder's presentation time minus the sample tables' time, found on the first frame. */
    private var ptsOffsetUs = 0L

    init {
        times =
            RandomAccessFile(file, "r").use { raf ->
                frameTimesFromMoov(
                    readMoov(raf.length()) { offset, length ->
                        val bytes = ByteArray(length)
                        raf.seek(offset)
                        raf.readFully(bytes)
                        bytes
                    },
                ).map { (it * US_PER_SEC).roundToLong() / US_PER_SEC }
            }
        require(times.isNotEmpty()) { "${file.name} has no frames" }
        extractor.setDataSource(file.absolutePath)
        val track =
            (0 until extractor.trackCount).firstOrNull {
                extractor
                    .getTrackFormat(it)
                    .getString(MediaFormat.KEY_MIME)
                    .orEmpty()
                    .startsWith("video/")
            }
        checkNotNull(track) { "${file.name} has no video track" }
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        val w = format.getInteger(MediaFormat.KEY_WIDTH)
        val h = format.getInteger(MediaFormat.KEY_HEIGHT)
        rotationDeg = if (format.containsKey(MediaFormat.KEY_ROTATION)) format.getInteger(MediaFormat.KEY_ROTATION) else 0
        uprightWidthPx = uprightWidth(w, h, rotationDeg)
        uprightHeightPx = uprightHeight(w, h, rotationDeg)
        colorSpace = colorSpaceOf(format)
        val frameBytes = w.toLong() * h * YUV_BYTES_PER_PIXEL
        cacheFrames = (CACHE_BYTES / frameBytes).toInt().coerceIn(MIN_CACHE_FRAMES, MAX_CACHE_FRAMES)
        keepBehind = cacheFrames * KEEP_BEHIND_SHARE / 100
        // CPU output buffers, as VideoFileSource: the decoder's surface buffers are not readable as YUV on every phone.
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
        decoder = MediaCodec.createDecoderByType(checkNotNull(format.getString(MediaFormat.KEY_MIME)))
        decoder.configure(format, null, null, 0)
        decoder.start()
        // The first output frame is frame 0: it ties the decoder's clock to the sample tables'.
        extractor.seekTo(0, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        var firstPtsUs = Long.MIN_VALUE
        decodeWhile { ptsUs, _ ->
            firstPtsUs = ptsUs
            false
        }
        check(firstPtsUs != Long.MIN_VALUE) { "${file.name}: the decoder gave no frame" }
        ptsOffsetUs = firstPtsUs - (times[0] * US_PER_SEC).roundToLong()
        seekTo(0)
    }

    /** The frame at [index] (clamped to the video), decoding it if it is not kept. Blocks; call off the main thread. */
    fun frame(index: Int): DecodedFrame {
        val target = index.coerceIn(0, times.lastIndex)
        cache[target]?.let { return it }
        if (nextIndex < 0 || target < nextIndex || target - nextIndex > MAX_DECODE_AHEAD) seekTo(target)
        var found: DecodedFrame? = null
        decodeWhile { ptsUs, image ->
            val i = indexOfPts(ptsUs)
            nextIndex = i + 1
            if (i >= target - keepBehind) remember(DecodedFrame(i, times[i], copyYuv(image), rotationDeg))
            if (i >= target) found = cache[i]
            i < target
        }
        // Past the end, or a frame the decoder skipped: the nearest one decoded
        return found ?: cache[target] ?: cache.values.minByOrNull { abs(it.index - target) } ?: error("no frame decoded")
    }

    /** The frame upright, in full resolution. */
    fun bitmap(
        frame: DecodedFrame,
        argb: IntArray = IntArray(uprightWidthPx * uprightHeightPx),
    ): Bitmap {
        yuvToUprightArgb(frame.yuv, frame.rotationDeg, uprightWidthPx, uprightHeightPx, colorSpace, argb)
        return Bitmap.createBitmap(argb, uprightWidthPx, uprightHeightPx, Bitmap.Config.ARGB_8888)
    }

    override fun close() {
        runCatching { decoder.stop() }
        decoder.release()
        extractor.release()
        cache.clear()
    }

    private fun seekTo(index: Int) {
        decoder.flush()
        inputDone = false
        val timeUs = (times[index] * US_PER_SEC).roundToLong() + ptsOffsetUs
        extractor.seekTo(maxOf(0L, timeUs), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        nextIndex = 0 // unknown until the first output frame; any value at or under the target keeps decoding
    }

    private fun remember(frame: DecodedFrame) {
        cache[frame.index] = frame
        while (cache.size > cacheFrames) cache.remove(cache.keys.first())
    }

    /** The frame whose sample-table time is nearest the decoder's presentation time. */
    private fun indexOfPts(ptsUs: Long): Int {
        val t = (ptsUs - ptsOffsetUs) / US_PER_SEC
        var lo = 0
        var hi = times.lastIndex
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (times[mid] < t) lo = mid + 1 else hi = mid
        }
        return if (lo > 0 && t - times[lo - 1] < times[lo] - t) lo - 1 else lo
    }

    /** Feeds the decoder and hands each output frame to [onFrame] until it returns false or the video ends. */
    private fun decodeWhile(onFrame: (ptsUs: Long, image: Image) -> Boolean) {
        val info = MediaCodec.BufferInfo()
        var idle = 0
        while (true) {
            if (!inputDone) {
                val inIndex = decoder.dequeueInputBuffer(TIMEOUT_US)
                if (inIndex >= 0) {
                    val buffer = checkNotNull(decoder.getInputBuffer(inIndex))
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) {
                        decoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        decoder.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val out = decoder.dequeueOutputBuffer(info, TIMEOUT_US)
            if (out < 0) {
                if (inputDone && ++idle > MAX_IDLE_POLLS) return // the decoder has nothing more
                continue
            }
            idle = 0
            val end = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
            var more = true
            if (info.size > 0) {
                val image = decoder.getOutputImage(out)
                if (image != null) {
                    try {
                        more = onFrame(info.presentationTimeUs, image)
                    } finally {
                        image.close()
                    }
                }
            }
            decoder.releaseOutputBuffer(out, false)
            if (end) {
                nextIndex = -1 // the decoder is drained: the next request seeks
                return
            }
            if (!more) return
        }
    }

    private companion object {
        /** About a second at 60 fps: a whole GOP of the app's recordings (1 s between sync frames). */
        const val MAX_CACHE_FRAMES = 64
        const val MIN_CACHE_FRAMES = 8

        /** Share of the cache kept behind the frame asked for (percent), for stepping back without a seek. */
        const val KEEP_BEHIND_SHARE = 62
        const val CACHE_BYTES = 96L * 1024 * 1024
        const val YUV_BYTES_PER_PIXEL = 1.5
        const val MAX_DECODE_AHEAD = 90
        const val LOAD_FACTOR = 0.75f
        const val TIMEOUT_US = 10_000L
        const val MAX_IDLE_POLLS = 50
        const val US_PER_SEC = 1e6

        /** A tightly packed copy of the image's planes: the decoder reuses its buffers. */
        fun copyYuv(image: Image): YuvFrame {
            val w = image.width
            val h = image.height
            val p = image.planes
            val y = packPlane(p[0].buffer, p[0].rowStride, p[0].pixelStride, w, h)
            val cw = (w + 1) / 2
            val ch = (h + 1) / 2
            val u = packPlane(p[1].buffer, p[1].rowStride, p[1].pixelStride, cw, ch)
            val v = packPlane(p[2].buffer, p[2].rowStride, p[2].pixelStride, cw, ch)
            return YuvFrame(
                w,
                h,
                YuvPlane(ByteBuffer.wrap(y), w, 1),
                YuvPlane(ByteBuffer.wrap(u), cw, 1),
                YuvPlane(ByteBuffer.wrap(v), cw, 1),
            )
        }

        fun packPlane(
            src: ByteBuffer,
            rowStride: Int,
            pixelStride: Int,
            w: Int,
            h: Int,
        ): ByteArray {
            val out = ByteArray(w * h)
            val b = src.duplicate()
            if (pixelStride == 1) {
                for (row in 0 until h) {
                    b.position(row * rowStride)
                    b.get(out, row * w, w)
                }
            } else {
                for (row in 0 until h) {
                    val base = row * rowStride
                    for (x in 0 until w) out[row * w + x] = b.get(base + x * pixelStride)
                }
            }
            return out
        }

        /** The YUV to RGB rule the file says it uses; HD video without a say is BT.709 limited range, as players assume. */
        fun colorSpaceOf(format: MediaFormat): YuvColorSpace {
            val standard = if (format.containsKey(MediaFormat.KEY_COLOR_STANDARD)) format.getInteger(MediaFormat.KEY_COLOR_STANDARD) else 0
            val range = if (format.containsKey(MediaFormat.KEY_COLOR_RANGE)) format.getInteger(MediaFormat.KEY_COLOR_RANGE) else 0
            val bt601 =
                standard == MediaFormat.COLOR_STANDARD_BT601_NTSC || standard == MediaFormat.COLOR_STANDARD_BT601_PAL
            val full = range == MediaFormat.COLOR_RANGE_FULL
            return when {
                bt601 && full -> YuvColorSpace.BT601_FULL
                bt601 -> YuvColorSpace.BT601_LIMITED
                full -> YuvColorSpace.BT709_FULL
                else -> YuvColorSpace.BT709_LIMITED
            }
        }
    }
}
