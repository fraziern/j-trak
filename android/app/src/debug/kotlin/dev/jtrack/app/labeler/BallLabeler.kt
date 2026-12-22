package dev.jtrack.app.labeler

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import dev.jtrack.app.capture.CapturedFrame
import dev.jtrack.app.detect.OnnxDetector
import dev.jtrack.core.detect.UNKNOWN_BALL_NAME
import dev.jtrack.core.detect.ballColorNames
import dev.jtrack.core.labeler.ClipLabels
import dev.jtrack.core.labeler.FrameLabel
import dev.jtrack.core.labeler.Handle
import dev.jtrack.core.labeler.LabelBox
import dev.jtrack.core.labeler.carryOver
import dev.jtrack.core.labeler.dragBox
import dev.jtrack.core.labeler.emptyLabels
import dev.jtrack.core.labeler.findFrame
import dev.jtrack.core.labeler.frameKey
import dev.jtrack.core.labeler.hitTest
import dev.jtrack.core.labeler.isUsableBox
import dev.jtrack.core.labeler.mergeDetections
import dev.jtrack.core.labeler.nextBallId
import dev.jtrack.core.labeler.normalizeBox
import dev.jtrack.core.labeler.previousFrames
import dev.jtrack.core.labeler.removeBox
import dev.jtrack.core.labeler.removeFrame
import dev.jtrack.core.labeler.upsertFrame
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import kotlin.math.hypot

/** Where a frame's boxes came from, as the web labeler's status line says. */
enum class FrameStatus(
    val text: String,
) {
    NONE("new frame"),
    SUGGESTED("suggested: check, then Accept"),
    DRAFT("edited, not accepted"),
    ACCEPTED("accepted"),
}

/** The model that pre-boxes frames: the app's own `ball-416`, on its own thread. */
class SuggestModel(
    val detector: OnnxDetector,
    val dispatcher: CoroutineDispatcher,
)

/**
 * The ball labeler (web `labeler.html`) for one clip: the same rules (carry-over and model suggestions, drafts,
 * Accept saves the frame's JPEG and the labels file, the label file format), driven by touch. All state is Compose
 * state, changed on the main thread; decoding, the model and file writes run on their own threads.
 */
class BallLabeler(
    private val files: LabelerFiles,
    val frames: VideoFrames,
    private val scope: CoroutineScope,
    private val decode: CoroutineDispatcher,
    private val saves: CoroutineScope,
    private val model: () -> SuggestModel?,
) {
    val clip: String = frames.file.name
    val widthPx = frames.uprightWidthPx.toDouble()
    val heightPx = frames.uprightHeightPx.toDouble()

    var labels by mutableStateOf(emptyLabels(clip, widthPx, heightPx))
        private set
    var index by mutableIntStateOf(0)
        private set
    var bitmap by mutableStateOf<Bitmap?>(null)
        private set
    var boxes by mutableStateOf<List<LabelBox>>(emptyList())
        private set
    var status by mutableStateOf(FrameStatus.NONE)
        private set
    var selected by mutableStateOf<Int?>(null)
        private set

    /** The ball for the next new box, when chosen with nothing selected. */
    var pendingBall by mutableStateOf<String?>(null)
        private set

    /** A box being drawn with a finger, not yet added. */
    var drawing by mutableStateOf<LabelBox?>(null)
        private set
    var suggest by mutableStateOf(true)
        private set
    var stride by mutableIntStateOf(DEFAULT_STRIDE)
        private set
    var saveStatus by mutableStateOf("–")
        private set
    var modelStatus by mutableStateOf("Model: loading…")
    var busy by mutableStateOf(false)
        private set

    /** The frame on screen; null while another one is loading (editing waits for it). */
    private var shown: DecodedFrame? = null
    private var shownTSec: Double? = null
    private val drafts = HashMap<String, List<LabelBox>>()
    private var navigation: Job? = null
    private var drag: Drag? = null
    private var suggestSeq = 0

    /** Set when the labeler closes: its video is being released, so nothing may decode any more. */
    private var closed = false

    private sealed class Drag(
        val before: List<LabelBox>,
        val selectedBefore: Int?,
    ) {
        class Edit(
            val i: Int,
            val handle: Handle,
            val start: LabelBox,
            val from: Offset,
            before: List<LabelBox>,
            selectedBefore: Int?,
        ) : Drag(before, selectedBefore)

        class Draw(
            val from: Offset,
            before: List<LabelBox>,
            selectedBefore: Int?,
        ) : Drag(before, selectedBefore)
    }

    /** Shows the first frame. Saved labels for another video size are refused, as on the web. */
    fun open(labelsOnDisk: ClipLabels?) {
        if (labelsOnDisk != null) {
            checkSameSize("labels", labelsOnDisk.videoWidthPx, labelsOnDisk.videoHeightPx, widthPx, heightPx)
            labels = labelsOnDisk
        }
        go(0)
    }

    /** Stops all decoding before the video is released; saves already queued still land. */
    fun close() {
        closed = true
        navigation?.cancel()
        suggestSeq++
    }

    val frameCount get() = frames.times.size

    fun tSec(i: Int = index) = frames.times[i.coerceIn(0, frames.times.lastIndex)]

    // --- navigation ---

    fun step(n: Int) = go(index + n)

    fun go(target: Int) {
        val i = target.coerceIn(0, frames.times.lastIndex)
        if (busy || closed) return
        leaveFrame()
        index = i
        navigation?.cancel()
        navigation =
            scope.launch {
                val (frame, bmp) = withContext(decode) { frames.frame(i).let { it to frames.bitmap(it) } }
                shown = frame
                bitmap = bmp
                index = frame.index
                enterFrame(frame)
            }
    }

    /** The next or previous accepted frame. */
    fun jumpToAccepted(direction: Int) {
        val t = tSec()
        val f = if (direction > 0) labels.frames.firstOrNull { it.tSec > t + EPS } else labels.frames.lastOrNull { it.tSec < t - EPS }
        if (f != null) {
            go(
                dev.jtrack.core.labeler
                    .frameIndexAt(frames.times, f.tSec),
            )
        }
    }

    fun cycleStride() {
        stride = STRIDES[(STRIDES.indexOf(stride) + 1) % STRIDES.size]
    }

    private fun leaveFrame() {
        val t = shownTSec
        if (t != null && status == FrameStatus.DRAFT) drafts[frameKey(t)] = boxes
        shown = null
        shownTSec = null
        boxes = emptyList()
        status = FrameStatus.NONE
        selected = null
        drag = null
        drawing = null
    }

    private fun enterFrame(frame: DecodedFrame) {
        val t = frame.tSec
        shownTSec = t
        selected = null
        val accepted = labels.findFrame(t)
        val draft = drafts[frameKey(t)]
        when {
            accepted != null -> {
                boxes = accepted.boxes
                status = FrameStatus.ACCEPTED
            }

            draft != null -> {
                boxes = draft
                status = FrameStatus.DRAFT
            }

            !suggest -> {
                boxes = emptyList()
                status = FrameStatus.NONE
            }

            else -> {
                boxes = carryOver(labels.previousFrames(t), t, widthPx, heightPx)
                status = if (boxes.isEmpty()) FrameStatus.NONE else FrameStatus.SUGGESTED
                suggestFromModel(false)
            }
        }
    }

    private fun canEdit() = shown != null && !busy

    // --- suggestions ---

    fun toggleSuggest() {
        suggest = !suggest
        if (suggest && (status == FrameStatus.NONE || status == FrameStatus.SUGGESTED)) suggestFromModel(false)
    }

    /**
     * Runs the model on the frame on screen and merges its boxes into the current ones ([mergeDetections]). Automatic
     * runs only touch unedited suggestions and are dropped if the frame changed or the user started editing meanwhile;
     * [force] (the Model button) applies to any frame as an edit (an accepted frame saves at once).
     */
    fun suggestFromModel(force: Boolean) {
        val frame = shown ?: return
        val m = model() ?: return
        val seq = ++suggestSeq
        scope.launch {
            val detected =
                runCatching {
                    withContext(m.dispatcher) {
                        m.detector.detect(CapturedFrame(frame.yuv, 0L, frame.rotationDeg, 0L)).detections.map { d ->
                            val ball = ballColorNames.getOrNull(d.classId) ?: UNKNOWN_BALL_NAME
                            LabelBox(ball, d.box.x1, d.box.y1, d.box.x2, d.box.y2)
                        }
                    }
                }.getOrElse {
                    if (seq == suggestSeq) modelStatus = "Model failed: ${it.message}"
                    return@launch
                }
            val stillHere = seq == suggestSeq && shown === frame && !busy && drag == null
            if (!stillHere) return@launch
            if (!force && (!suggest || (status != FrameStatus.SUGGESTED && status != FrameStatus.NONE))) return@launch
            boxes = mergeDetections(boxes, detected.filter(::isUsableBox), MAX_JUMP_OF_DIAGONAL * hypot(widthPx, heightPx))
            if (force) edited() else status = if (boxes.isEmpty()) FrameStatus.NONE else FrameStatus.SUGGESTED
        }
    }

    // --- editing ---

    /** After any box edit: accepted frames save at once; others become drafts until accepted. */
    private fun edited() {
        val t = shownTSec
        if (status == FrameStatus.ACCEPTED && t != null) {
            labels = labels.upsertFrame(FrameLabel(t, boxes))
            queueSave()
        } else {
            status = FrameStatus.DRAFT
        }
    }

    fun setBall(ball: String) {
        val i = selected
        if (i == null || i !in boxes.indices) {
            pendingBall = if (pendingBall == ball) null else ball
            return
        }
        if (!canEdit()) return
        boxes = boxes.mapIndexed { j, b -> if (j == i) b.copy(ball = ball) else b }
        edited()
    }

    fun deleteSelected() {
        val i = selected ?: return
        if (!canEdit()) return
        boxes = removeBox(boxes, i, status == FrameStatus.ACCEPTED)
        selected = null
        edited()
    }

    fun selectNext() {
        if (boxes.isEmpty()) return
        selected = ((selected ?: -1) + 1) % boxes.size
    }

    /** A finger down at [p] (video px); [tolPx]: how close to an edge grabs it. */
    fun press(
        p: Offset,
        tolPx: Double,
    ) {
        drag = null
        if (!canEdit()) return
        val hit = hitTest(boxes, p.x.toDouble(), p.y.toDouble(), tolPx, selected)
        drag =
            if (hit != null) {
                val d = Drag.Edit(hit.index, hit.handle, boxes[hit.index], p, boxes, selected)
                selected = hit.index
                d
            } else {
                Drag.Draw(p, boxes, selected)
            }
    }

    fun move(p: Offset) {
        when (val d = drag) {
            is Drag.Edit -> {
                val moved = dragBox(d.start, d.handle, (p.x - d.from.x).toDouble(), (p.y - d.from.y).toDouble(), widthPx, heightPx)
                boxes = boxes.mapIndexed { j, b -> if (j == d.i) moved else b }
            }

            is Drag.Draw -> {
                drawing =
                    normalizeBox(
                        LabelBox(newBall(), d.from.x.toDouble(), d.from.y.toDouble(), p.x.toDouble(), p.y.toDouble()),
                        widthPx,
                        heightPx,
                    )
            }

            null -> Unit
        }
    }

    fun release(
        p: Offset,
        moved: Boolean,
    ) {
        val d = drag ?: return
        drag = null
        when (d) {
            is Drag.Edit ->
                if (!moved) {
                    boxes = d.before // a tap: wiggles under the touch slop are not an edit
                } else if (boxes != d.before) {
                    edited()
                }
            is Drag.Draw -> {
                val drawn = drawing
                drawing = null
                if (moved) {
                    if (drawn != null && isUsableBox(drawn)) addBox(drawn)
                } else if (d.selectedBefore != null) {
                    selected = null // a tap beside the boxes deselects first
                } else {
                    addBox(boxOfTypicalSize(p))
                }
            }
        }
    }

    fun cancelGesture() {
        val d = drag ?: return
        boxes = d.before
        selected = d.selectedBefore
        drag = null
        drawing = null
    }

    private fun newBall() = pendingBall ?: nextBallId(boxes)

    private fun addBox(box: LabelBox) {
        boxes = boxes + box
        selected = boxes.lastIndex
        pendingBall = null
        edited()
    }

    /** A tap on an empty spot: a box the size of the balls nearby (this frame's, else the last accepted frame's). */
    private fun boxOfTypicalSize(p: Offset): LabelBox {
        val t = shownTSec ?: 0.0
        val sample =
            boxes.ifEmpty {
                labels
                    .previousFrames(t)
                    .firstOrNull()
                    ?.boxes
                    .orEmpty()
            }
        val sides = sample.map { maxOf(it.x2 - it.x1, it.y2 - it.y1) }.sorted()
        val side = if (sides.isEmpty()) DEFAULT_BOX_OF_WIDTH * widthPx else sides[sides.size / 2]
        val half = side / 2
        val box = LabelBox(newBall(), p.x - half, p.y - half, p.x + half, p.y + half)
        return dragBox(box, Handle.MOVE, 0.0, 0.0, widthPx, heightPx) // inside the frame, same size
    }

    // --- accepting and saving ---

    fun accept() {
        val frame = shown ?: return
        val bmp = bitmap ?: return
        if (!canEdit()) return
        val t = frame.tSec
        val accepted = boxes
        busy = true
        saveStatus = "saving frame…"
        scope.launch {
            val ok =
                // On the save thread, so an Un-accept's delete of this picture cannot overtake it
                runCatching { saves.async { files.saveFrameImage(clip, frameKey(t), bmp) }.await() }
                    .onFailure { saveStatus = "Saving the frame failed: ${it.message}" }
                    .isSuccess
            busy = false
            if (!ok) return@launch
            labels = labels.upsertFrame(FrameLabel(t, accepted))
            drafts.remove(frameKey(t))
            status = FrameStatus.ACCEPTED
            queueSave()
            step(stride)
        }
    }

    fun unaccept() {
        val t = shownTSec ?: return
        if (!canEdit() || status != FrameStatus.ACCEPTED) return
        labels = labels.removeFrame(t)
        status = FrameStatus.DRAFT
        queueSave()
        // Ordered after the labels save on the same thread, so a quick re-accept cannot lose its picture
        saves.launch { runCatching { files.deleteFrameImage(clip, frameKey(t)) } }
    }

    /** Saves the whole labels file; saves run one after another on their own thread, so the last one wins. */
    private fun queueSave() {
        val snapshot = labels
        saveStatus = "saving…"
        saves.launch {
            val result = runCatching { files.saveLabels(snapshot) }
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
        val STRIDES = listOf(1, 2, 5, 10, 30)
        const val DEFAULT_STRIDE = 10

        /** Jump cap for leftover boxes in a model merge, as the web labeler: 15% of the frame's diagonal. */
        const val MAX_JUMP_OF_DIAGONAL = 0.15
        const val DEFAULT_BOX_OF_WIDTH = 0.025
        private const val EPS = 1e-6
    }
}
