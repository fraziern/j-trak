package dev.jtrack.app.capture

import android.graphics.ImageFormat
import android.media.Image
import android.media.ImageReader
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Handler
import android.os.HandlerThread
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** The clip's size once upright, and its rotation metadata. */
data class VideoInfo(
    val widthPx: Int,
    val heightPx: Int,
    val rotationDeg: Int,
)

/**
 * Decodes a video file frame by frame (MediaExtractor and MediaCodec into an ImageReader), so a recorded clip goes
 * through the same YUV pipeline as the camera. It never drops a frame: each frame is handed to [run]'s callback and
 * decoding waits until the callback returns. A dev tool (SPEC 3.4), like the web app's clip player.
 */
class VideoFileSource(
    private val file: File,
) {
    /** Decodes the whole file; [onFrame] gets each decoded image and its presentation time in microseconds. */
    fun run(
        onInfo: (VideoInfo) -> Unit,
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
        val thread = HandlerThread("clip-images").also { it.start() }
        val reader = ImageReader.newInstance(width, height, ImageFormat.YUV_420_888, READER_IMAGES)
        val images = LinkedBlockingQueue<Image>()
        reader.setOnImageAvailableListener({ r -> r.acquireNextImage()?.let { images.put(it) } }, Handler(thread.looper))
        val decoder = MediaCodec.createDecoderByType(checkNotNull(format.getString(MediaFormat.KEY_MIME)))
        try {
            decoder.configure(format, reader.surface, null, 0)
            decoder.start()
            decode(extractor, decoder, images, rotation, onFrame)
        } finally {
            runCatching { decoder.stop() }
            decoder.release()
            reader.close()
            thread.quitSafely()
            extractor.release()
        }
    }

    private fun decode(
        extractor: MediaExtractor,
        decoder: MediaCodec,
        images: LinkedBlockingQueue<Image>,
        rotation: Int,
        onFrame: (Image, Long, Int) -> Unit,
    ) {
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        while (!outputDone) {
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
                val render = info.size > 0
                decoder.releaseOutputBuffer(out, render)
                if (render) {
                    val image = images.poll(IMAGE_TIMEOUT_S, TimeUnit.SECONDS) ?: error("the decoder gave no image")
                    try {
                        onFrame(image, info.presentationTimeUs, rotation)
                    } finally {
                        image.close()
                    }
                }
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
            }
        }
    }

    private fun isVideo(f: MediaFormat): Boolean = f.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/")

    private companion object {
        const val QUARTER = 90
        const val THREE_QUARTERS = 270
        const val READER_IMAGES = 3
        const val TIMEOUT_US = 10_000L
        const val IMAGE_TIMEOUT_S = 5L
    }
}
