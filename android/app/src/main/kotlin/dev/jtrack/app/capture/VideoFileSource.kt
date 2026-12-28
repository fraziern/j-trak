package dev.jtrack.app.capture

import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import dev.jtrack.core.detect.YuvColorSpace
import java.io.File

/** The clip's size once upright, and its rotation metadata. */
data class VideoInfo(
    val widthPx: Int,
    val heightPx: Int,
    val rotationDeg: Int,
)

/** A clip's raw frame size, its rotation metadata and its colors. */
data class ClipFormat(
    val widthPx: Int,
    val heightPx: Int,
    val rotationDeg: Int,
    val colorSpace: YuvColorSpace,
)

/** The YUV matrix a clip's metadata names; HD video that does not say is BT.709, limited range. */
internal fun clipColorSpace(
    standard: Int?,
    range: Int?,
): YuvColorSpace {
    val full = range == MediaFormat.COLOR_RANGE_FULL
    return when (standard) {
        MediaFormat.COLOR_STANDARD_BT601_PAL, MediaFormat.COLOR_STANDARD_BT601_NTSC ->
            if (full) YuvColorSpace.BT601_FULL else YuvColorSpace.BT601_LIMITED
        else -> if (full) YuvColorSpace.BT709_FULL else YuvColorSpace.BT709_LIMITED
    }
}

/**
 * Decodes a video file frame by frame (MediaExtractor and MediaCodec into an ImageReader), so a recorded clip goes
 * through the same YUV pipeline as the camera. It never drops a frame: each frame is handed to [run]'s callback and
 * decoding waits until the callback returns. A dev tool (SPEC 3.4), like the web app's clip player.
 */
class VideoFileSource(
    private val file: File,
) {
    /** What the file says about its video, without decoding it. */
    fun info(): ClipFormat {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            val track = (0 until extractor.trackCount).firstOrNull { isVideo(extractor.getTrackFormat(it)) }
            checkNotNull(track) { "${file.name} has no video track" }
            val format = extractor.getTrackFormat(track)

            fun int(key: String) = if (format.containsKey(key)) format.getInteger(key) else null
            return ClipFormat(
                format.getInteger(MediaFormat.KEY_WIDTH),
                format.getInteger(MediaFormat.KEY_HEIGHT),
                int(MediaFormat.KEY_ROTATION) ?: 0,
                clipColorSpace(int(MediaFormat.KEY_COLOR_STANDARD), int(MediaFormat.KEY_COLOR_RANGE)),
            )
        } finally {
            extractor.release()
        }
    }

    /** Decodes the file, to its end or until [keepGoing] is false; [onFrame] gets each decoded image and its presentation time in microseconds. */
    fun run(
        onInfo: (VideoInfo) -> Unit,
        keepGoing: () -> Boolean = { true },
        onFrame: (image: Image, ptsUs: Long, rotationDeg: Int) -> Unit,
    ) {
        val extractor = MediaExtractor()
        extractor.setDataSource(file.absolutePath)
        val track = (0 until extractor.trackCount).firstOrNull { isVideo(extractor.getTrackFormat(it)) }
        checkNotNull(track) { "${file.name} has no video track" }
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        val width = format.getInteger(MediaFormat.KEY_WIDTH)
        val height = format.getInteger(MediaFormat.KEY_HEIGHT)
        val rotation = if (format.containsKey(MediaFormat.KEY_ROTATION)) format.getInteger(MediaFormat.KEY_ROTATION) else 0
        val quarter = rotation == QUARTER || rotation == THREE_QUARTERS
        onInfo(VideoInfo(if (quarter) height else width, if (quarter) width else height, rotation))
        // CPU output buffers, not a surface: the decoder's surface buffers are not readable as YUV on every phone.
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
        val decoder = MediaCodec.createDecoderByType(checkNotNull(format.getString(MediaFormat.KEY_MIME)))
        try {
            decoder.configure(format, null, null, 0)
            decoder.start()
            decode(extractor, decoder, rotation, keepGoing, onFrame)
        } finally {
            runCatching { decoder.stop() }
            decoder.release()
            extractor.release()
        }
    }

    private fun decode(
        extractor: MediaExtractor,
        decoder: MediaCodec,
        rotation: Int,
        keepGoing: () -> Boolean,
        onFrame: (Image, Long, Int) -> Unit,
    ) {
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        while (!outputDone && keepGoing()) {
            if (!inputDone) {
                val index = decoder.dequeueInputBuffer(TIMEOUT_US)
                if (index >= 0) {
                    val buffer = checkNotNull(decoder.getInputBuffer(index))
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) {
                        decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        decoder.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val out = decoder.dequeueOutputBuffer(info, TIMEOUT_US)
            if (out >= 0) {
                if (info.size > 0) {
                    val image = checkNotNull(decoder.getOutputImage(out)) { "the decoder gave no image" }
                    try {
                        onFrame(image, info.presentationTimeUs, rotation)
                    } finally {
                        image.close()
                    }
                }
                decoder.releaseOutputBuffer(out, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
            }
        }
    }

    private fun isVideo(f: MediaFormat): Boolean = f.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/")

    private companion object {
        const val QUARTER = 90
        const val THREE_QUARTERS = 270
        const val TIMEOUT_US = 10_000L
    }
}
