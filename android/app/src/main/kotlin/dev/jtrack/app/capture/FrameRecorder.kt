package dev.jtrack.app.capture

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.util.Log
import android.view.Surface
import java.io.File

/**
 * Dev tool: records the camera's own frames (the ones the detector sees, before any processing) to an MP4 on the
 * phone, so phone footage can be labeled, replayed through the app (clip runs) and used to train the detector. The
 * camera writes into [surface] directly (hardware H.264, no copies on the CPU), only while the capture request
 * targets it. Make one per camera run: [surface] must exist before the camera session is made.
 *
 * Times: each sample keeps the timestamp the camera gave the encoder: the sensor's, but on the monotonic clock even
 * when the camera's own timestamps are on the boot clock (the caller adds the difference). Nothing leaves the phone.
 */
class FrameRecorder(
    private val widthPx: Int,
    private val heightPx: Int,
    private val fps: Int,
) {
    /** The camera's extra output. */
    val surface: Surface = MediaCodec.createPersistentInputSurface()

    private var codec: MediaCodec = prepared()
    private var muxer: MediaMuxer? = null
    private var drain: Thread? = null

    /** The camera's timestamp of the first frame written (monotonic clock, see above), or null before one. */
    @Volatile var firstFrameSensorNs: Long? = null
        private set

    @Volatile var recording = false
        private set

    private fun prepared(): MediaCodec {
        val format =
            MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, widthPx, heightPx).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
        return MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).also {
            it.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            it.setInputSurface(surface)
        }
    }

    /**
     * Starts writing [file]; [rotationDeg] (clockwise, to upright) goes in the file's metadata, so players and the
     * app's clip runs turn it upright. Call before the camera targets [surface].
     */
    fun start(
        file: File,
        rotationDeg: Int,
    ) {
        check(!recording) { "already recording" }
        val m = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        m.setOrientationHint(rotationDeg)
        muxer = m
        firstFrameSensorNs = null
        codec.start()
        recording = true
        drain = Thread({ drainLoop(codec, m) }, "recorder").also(Thread::start)
    }

    /** Ends the file (after the camera stopped targeting [surface]) and readies the encoder for the next one. */
    fun stop() {
        if (!recording) return
        recording = false
        runCatching { codec.signalEndOfInputStream() }
        drain?.join(STOP_WAIT_MS)
        drain = null
        runCatching { muxer?.stop() }.onFailure { Log.w(TAG, "recording not finished", it) }
        runCatching { muxer?.release() }
        muxer = null
        runCatching { codec.stop() }
        codec.release()
        codec = prepared()
    }

    /** Frees the encoder and the surface (the camera run is over). */
    fun release() {
        stop()
        runCatching { codec.release() }
        surface.release()
    }

    private fun drainLoop(
        c: MediaCodec,
        m: MediaMuxer,
    ) {
        val info = MediaCodec.BufferInfo()
        var track = -1
        try {
            while (true) {
                val i = c.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        track = m.addTrack(c.outputFormat)
                        m.start()
                    }
                    i >= 0 -> {
                        val codecConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (track >= 0 && info.size > 0 && !codecConfig) {
                            if (firstFrameSensorNs == null) firstFrameSensorNs = info.presentationTimeUs * NS_PER_US
                            m.writeSampleData(track, checkNotNull(c.getOutputBuffer(i)), info)
                        }
                        c.releaseOutputBuffer(i, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                    !recording && i == MediaCodec.INFO_TRY_AGAIN_LATER && track < 0 -> return // stopped before a frame
                }
            }
        } catch (e: IllegalStateException) {
            Log.w(TAG, "recording stopped", e)
        }
    }

    private companion object {
        const val TAG = "jtrak"

        /** About 16 Mbit/s for 720p at 60 fps: detail enough to label small, fast balls (about 120 MB a minute). */
        const val BIT_RATE = 16_000_000
        const val TIMEOUT_US = 10_000L
        const val STOP_WAIT_MS = 3000L
        const val NS_PER_US = 1000L
    }
}
