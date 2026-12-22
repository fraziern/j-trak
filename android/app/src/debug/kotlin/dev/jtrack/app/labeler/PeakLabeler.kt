package dev.jtrack.app.labeler

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import dev.jtrack.core.labeler.ClipPeaks
import dev.jtrack.core.labeler.PeakLabel
import dev.jtrack.core.labeler.addPeak
import dev.jtrack.core.labeler.emptyPeaks
import dev.jtrack.core.labeler.frameIndexAt
import dev.jtrack.core.labeler.neighborPeak
import dev.jtrack.core.labeler.pickPeak
import dev.jtrack.core.labeler.pruneAdded
import dev.jtrack.core.labeler.removePeak
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/**
 * The peak labeler (web `peaks.html`) for one clip: play slowly, stop near the top of a throw, step to the frame where
 * the ball is highest and tap its center. The same marks file and rules (a re-tap nearby corrects a mark, undo forgets
 * replaced marks). While a finger is down a loupe shows the spot magnified; the mark goes where the finger lifts.
 */
class PeakLabeler(
    private val files: LabelerFiles,
    val frames: VideoFrames,
    private val scope: CoroutineScope,
    private val decode: CoroutineDispatcher,
    private val saves: CoroutineScope,
) {
    val clip: String = frames.file.name
    val widthPx = frames.uprightWidthPx.toDouble()
    val heightPx = frames.uprightHeightPx.toDouble()

    var data by mutableStateOf(emptyPeaks(clip, widthPx, heightPx))
        private set
    var index by mutableIntStateOf(0)
        private set
    var bitmap by mutableStateOf<Bitmap?>(null)
        private set
    var playing by mutableStateOf(false)
        private set
    var speed by mutableStateOf(DEFAULT_SPEED)
        private set

    /** Where the finger is (video px) while it is down: the loupe's center. */
    var finger by mutableStateOf<Offset?>(null)
        private set
    var saveStatus by mutableStateOf("–")
        private set

    /** Marks in the order they were added, for undo (Compose state: it enables the Undo button). */
    private var added by mutableStateOf<List<PeakLabel>>(emptyList())
    private var shownIndex = -1
    private var navigation: Job? = null
    private var player: Job? = null

    /** Set when the labeler closes: its video is being released, so nothing may decode any more. */
    private var closed = false

    val frameCount get() = frames.times.size

    fun tSec(i: Int = index) = frames.times[i.coerceIn(0, frames.times.lastIndex)]

    /** Shows the first frame. Saved marks for another video size are refused, as on the web. */
    fun open(onDisk: ClipPeaks?) {
        if (onDisk != null) {
            checkSameSize("peaks", onDisk.videoWidthPx, onDisk.videoHeightPx, widthPx, heightPx)
            data = onDisk
        }
        go(0)
    }

    /** Stops playback and decoding before the video is released; saves already queued still land. */
    fun close() {
        closed = true
        pause()
        navigation?.cancel()
    }

    // --- navigation and playback ---

    fun step(n: Int) {
        pause()
        go(index + n)
    }

    fun seek(target: Int) {
        pause()
        go(target)
    }

    private fun go(target: Int) {
        if (closed) return
        val i = target.coerceIn(0, frames.times.lastIndex)
        index = i
        shownIndex = -1
        navigation?.cancel()
        navigation = scope.launch { show(i) }
    }

    private suspend fun show(i: Int) {
        val (frame, bmp) = withContext(decode) { frames.frame(i).let { it to frames.bitmap(it) } }
        bitmap = bmp
        index = frame.index
        shownIndex = frame.index
    }

    fun togglePlay() = if (playing) pause() else play()

    fun cycleSpeed() {
        speed = SPEEDS[(SPEEDS.indexOf(speed) + 1) % SPEEDS.size]
        if (playing) {
            pause()
            play()
        }
    }

    /** Plays at [speed] from the frame on screen, skipping frames the decoder cannot keep up with. */
    private fun play() {
        if (closed || index >= frames.times.lastIndex) return
        navigation?.cancel()
        playing = true
        val t0 = tSec()
        val wall0 = System.nanoTime()
        player =
            scope.launch {
                while (isActive) {
                    val t = t0 + (System.nanoTime() - wall0) / NS_PER_SEC * speed
                    val target = frameIndexAt(frames.times, t)
                    if (target > shownIndex || shownIndex < 0) show(target) else delay(POLL_MS)
                    if (target >= frames.times.lastIndex) break
                }
                playing = false
            }
    }

    fun pause() {
        player?.cancel()
        player = null
        playing = false
    }

    fun jumpToMark(direction: Int) {
        val target = data.neighborPeak(tSec(), direction) ?: return
        seek(frameIndexAt(frames.times, target.tSec))
    }

    // --- marking ---

    fun press(p: Offset) {
        pause()
        finger = p
    }

    fun move(p: Offset) {
        if (finger != null) finger = p
    }

    /** Lifting marks the apex there; a long press without moving on a mark deletes that mark instead. */
    fun release(
        p: Offset,
        moved: Boolean,
        heldMs: Long,
    ) {
        if (finger == null) return
        finger = null
        if (shownIndex != index) return // the frame on screen is still loading
        val t = tSec()
        if (!moved && heldMs >= LONG_PRESS_MS) {
            data.pickPeak(t, p.x.toDouble(), p.y.toDouble())?.let { commit(data.removePeak(it)) }
            return
        }
        if (p.x < 0 || p.y < 0 || p.x > widthPx || p.y > heightPx) return
        val label = PeakLabel(t, p.x.toDouble(), p.y.toDouble())
        val next = data.addPeak(label)
        // A correction replaces nearby marks on this frame, so undo must forget the replaced ones too.
        added = next.pruneAdded(added + label)
        commit(next)
    }

    fun cancelGesture() {
        finger = null
    }

    fun undo() {
        val last = added.lastOrNull() ?: return
        added = added.dropLast(1)
        commit(data.removePeak(last))
    }

    val canUndo get() = added.isNotEmpty()

    private fun commit(next: ClipPeaks) {
        data = next
        added = next.pruneAdded(added)
        val snapshot = next
        saveStatus = "saving…"
        saves.launch {
            val result = runCatching { files.savePeaks(snapshot) }
            withContext(Dispatchers.Main) {
                saveStatus =
                    result.fold(
                        { "saved ${DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date())}" },
                        { "Saving failed: ${it.message}" },
                    )
            }
        }
    }

    companion object {
        val SPEEDS = listOf(0.1, 0.25, 0.5, 1.0)
        const val DEFAULT_SPEED = 0.25

        /** Marks this close in time stay on screen (solid on this frame, faint on neighbors), as on the web. */
        const val SHOW_WINDOW_SEC = 0.5
        const val LONG_PRESS_MS = 500L
        private const val POLL_MS = 4L
        private const val NS_PER_SEC = 1e9
    }
}
