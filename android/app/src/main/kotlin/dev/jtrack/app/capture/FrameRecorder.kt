package dev.jtrack.app.capture

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Bundle
import android.util.Log
import android.view.Surface
import java.io.File

/**
 * The track log's time of a video's first frame (log time = video time + this): its camera timestamp, already put on
 * the camera's clock, less the log's start; null when either is unknown.
 */
fun firstFrameLogSec(
    firstFrameSensorNs: Long?,
    logStartSensorNs: Long?,
): Double? = if (firstFrameSensorNs == null || logStartSensorNs == null) null else (firstFrameSensorNs - logStartSensorNs) / NS_PER_SEC

/** The frame rate of [frames] frames written from [firstNs] to [lastNs]; null with fewer than 2 or no time between. */
fun framesPerSec(
    frames: Long,
    firstNs: Long?,
    lastNs: Long?,
): Double? =
    if (frames < 2 || firstNs == null || lastNs == null || lastNs <= firstNs) null else (frames - 1) * NS_PER_SEC / (lastNs - firstNs)

/**
 * Whether the encoder's sample at [sampleNs] goes in a file started at [startedNs] (both on the monotonic clock).
 * The persistent input surface keeps a frame that reached it after the last file ended, and gives it to the next
 * encoder first: a frame from before the start, often from the last round (seen 14 and 38 s old, 2026-12-22). Such a
 * frame is dropped, and so is every sample after it until a key frame ([isKeyFrame]), which the first kept sample must
 * be ([wroteAny]: one was kept already), since the samples between are predicted from the dropped one.
 *
 * Only the file's first [MAX_LEFTOVER_SAMPLES] samples ([samplesSeen] came before this one) are checked against the
 * start: the leftover is one frame, and the samples' clock is the monotonic one on the Fold (the sidecar's sync
 * proves it) but not known on every phone; on one whose clock ran behind, checking every sample would drop them all.
 */
fun keepsSample(
    sampleNs: Long,
    startedNs: Long,
    isKeyFrame: Boolean,
    wroteAny: Boolean,
    samplesSeen: Int,
): Boolean = (sampleNs >= startedNs || samplesSeen >= MAX_LEFTOVER_SAMPLES) && (wroteAny || isKeyFrame)

/** How many of a file's first samples [keepsSample] checks for a leftover frame. */
const val MAX_LEFTOVER_SAMPLES = 3

private const val NS_PER_SEC = 1e9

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

    private var codec: MediaCodec =
        try {
            prepared()
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            surface.release()
            throw e
        }
    private var muxer: MediaMuxer? = null
    private var drain: Thread? = null

    /** The camera's timestamp of the first frame written (monotonic clock, see above), or null before one. */
    @Volatile var firstFrameSensorNs: Long? = null
        private set

    @Volatile private var lastFrameSensorNs: Long? = null

    @Volatile private var framesWritten = 0L

    /** When the current file started (monotonic clock, as the samples' times). */
    @Volatile private var startedNs = 0L

    /** The last file's measured frame rate (the camera may have fallen back to 30 fps), or null without 2 frames. */
    fun measuredFps(): Double? = framesPerSec(framesWritten, firstFrameSensorNs, lastFrameSensorNs)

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
        try {
            m.setOrientationHint(rotationDeg)
            codec.start()
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            runCatching { m.release() }
            throw e
        }
        muxer = m
        // Before the camera targets the surface (the caller's next step), so every frame of this round is later.
        startedNs = System.nanoTime()
        firstFrameSensorNs = null
        lastFrameSensorNs = null
        framesWritten = 0
        recording = true
        drain = Thread({ drainLoop(codec, m) }, "recorder").also(Thread::start)
    }

    /**
     * Ends the file (after the camera stopped targeting [surface]) and readies the encoder for the next one. False when
     * the file could not be finished (a full phone, or no frames): such an MP4 has no index, so nothing can play it.
     */
    fun stop(): Boolean {
        if (!recording) return false
        recording = false
        runCatching { codec.signalEndOfInputStream() }
        drain?.let { d ->
            d.join(STOP_WAIT_MS)
            if (d.isAlive) {
                // No end of stream: stopping the codec makes the drain loop throw and leave, so the muxer below is
                // never stopped while it still writes.
                runCatching { codec.stop() }
                d.join(STOP_WAIT_MS)
            }
        }
        drain = null
        val finished = runCatching { checkNotNull(muxer).stop() }.onFailure { Log.w(TAG, "recording not finished", it) }.isSuccess
        runCatching { muxer?.release() }
        muxer = null
        runCatching { codec.stop() }
        codec.release()
        codec = prepared()
        return finished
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
        var askedForKeyFrame = false
        var samplesSeen = 0
        var dropped = 0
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
                            val ns = info.presentationTimeUs * NS_PER_US
                            val key = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
                            if (keepsSample(ns, startedNs, key, firstFrameSensorNs != null, samplesSeen)) {
                                if (firstFrameSensorNs == null) {
                                    firstFrameSensorNs = ns
                                    if (dropped > 0) Log.i(TAG, "recorder: dropped $dropped frames before the first key frame")
                                }
                                m.writeSampleData(track, checkNotNull(c.getOutputBuffer(i)), info)
                                lastFrameSensorNs = ns
                                framesWritten++
                            } else {
                                dropped++
                                if (!askedForKeyFrame) {
                                    // A leftover frame (see keepsSample): a key frame now, not at the next interval.
                                    askedForKeyFrame = true
                                    Log.i(TAG, "recorder: dropped a frame from ${(startedNs - ns) / NS_PER_MS} ms before the start")
                                    runCatching {
                                        c.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
                                    }
                                }
                            }
                            samplesSeen++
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
        const val NS_PER_MS = 1_000_000L
    }
}
