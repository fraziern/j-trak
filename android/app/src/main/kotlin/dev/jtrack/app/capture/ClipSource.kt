package dev.jtrack.app.capture

import android.media.Image
import android.util.Log
import dev.jtrack.core.detect.YuvColorSpace
import java.io.File

/**
 * Plays a recorded clip as if it were the front camera, for the demo build (docs/android.md): in real time, over and
 * over, with timestamps that keep rising from one pass to the next. [onImage] gets each frame on the clip's thread and
 * must copy what it needs. [onLost] is called (clip thread) if the clip cannot be played on.
 */
class ClipSource(
    private val clip: File,
    private val onLost: (String) -> Unit,
    private val onImage: (image: Image, timestampNs: Long) -> Unit,
) : FrameSource {
    private val video = VideoFileSource(clip)

    /** Read once, and before [start]: the detector is made first and needs the colors. */
    private val format by lazy {
        check(clip.isFile) { "copy a video to ${clip.path}" }
        video.info()
    }
    private var thread: Thread? = null

    @Volatile private var stopped = false

    @Volatile override var info: CameraInfo? = null
        private set

    override val colorSpace: YuvColorSpace get() = format.colorSpace

    override val exposure: Exposure? = null
    override val canSetShutter = false
    override val canRecord = false

    /** The clip has its own rotation; how the phone is held does not matter. */
    override fun uprightRotationDeg(displayRotationDeg: Int): Int = format.rotationDeg

    override fun start() {
        // "Front", so the picture is mirrored like the camera's.
        info = CameraInfo(clip.name, "clip", format.widthPx, format.heightPx, "[clip]", 0, true, "clip")
        synchronized(this) {
            if (stopped) return
            thread = Thread(::play, "clip-source").also(Thread::start)
        }
    }

    private fun play() {
        val clock = ClipClock()
        try {
            while (!stopped) {
                clock.newPass(System.nanoTime())
                video.run({}, { !stopped }) { image, ptsUs, _ ->
                    val dueNs = clock.timestampNs(ptsUs)
                    val waitNs = dueNs - System.nanoTime()
                    if (waitNs > 0) Thread.sleep(waitNs / NS_PER_MS, (waitNs % NS_PER_MS).toInt())
                    if (!stopped) onImage(image, dueNs)
                }
            }
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            if (stopped) return
            Log.e("jtrak", "clip source failed", e)
            onLost("the clip stopped (${e.message})")
        }
    }

    override fun setShutter(ns: Long?) = Unit

    override fun setRecording(on: Boolean) = false

    override fun stop() {
        val playing =
            synchronized(this) {
                stopped = true
                thread.also { thread = null }
            }
        if (playing !== Thread.currentThread()) playing?.join(JOIN_MS)
    }

    private companion object {
        const val NS_PER_MS = 1_000_000L
        const val JOIN_MS = 1000L
    }
}

/** Turns a looping clip's presentation times into times on the system clock that never go back. */
internal class ClipClock {
    private var passStartNs = 0L
    private var firstPtsUs: Long? = null
    private var lastNs = Long.MIN_VALUE

    /** The clip starts again: its next frame is due [nowNs], or a frame after the last one if that is later. */
    fun newPass(nowNs: Long) {
        passStartNs = if (lastNs == Long.MIN_VALUE) nowNs else maxOf(nowNs, lastNs + FRAME_NS)
        firstPtsUs = null
    }

    /** When the frame with presentation time [ptsUs] is due. */
    fun timestampNs(ptsUs: Long): Long {
        val first = firstPtsUs ?: ptsUs.also { firstPtsUs = it }
        return (passStartNs + (ptsUs - first) * NS_PER_US).also { lastNs = it }
    }

    private companion object {
        const val NS_PER_US = 1000L
        const val FRAME_NS = 16_666_667L
    }
}
