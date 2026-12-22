package dev.jtrack.app.labeler

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Where the video sits on the stage: screen = video * scale + offset. Two fingers zoom and pan it. */
@Stable
class StageView {
    var scale by mutableFloatStateOf(1f)
    var offsetX by mutableFloatStateOf(0f)
    var offsetY by mutableFloatStateOf(0f)
    var stageSize by mutableStateOf(Size.Zero)
    private var fitScale = 1f
    private var videoW = 0f
    private var videoH = 0f

    /** Shows the whole video, centered. */
    fun fit(
        videoWidthPx: Int,
        videoHeightPx: Int,
    ) {
        videoW = videoWidthPx.toFloat()
        videoH = videoHeightPx.toFloat()
        if (stageSize.width <= 0f || videoW <= 0f) return
        fitScale = min(stageSize.width / videoW, stageSize.height / videoH)
        scale = fitScale
        offsetX = (stageSize.width - videoW * scale) / 2
        offsetY = (stageSize.height - videoH * scale) / 2
    }

    fun refit() = fit(videoW.toInt(), videoH.toInt())

    fun toVideo(p: Offset): Offset = Offset((p.x - offsetX) / scale, (p.y - offsetY) / scale)

    fun toScreen(
        x: Double,
        y: Double,
    ): Offset = Offset(x.toFloat() * scale + offsetX, y.toFloat() * scale + offsetY)

    /** Zooms by [zoom] about [centroid] and pans by [pan] (screen px), within 1x to [MAX_ZOOM]x of the fit. */
    fun transform(
        centroid: Offset,
        pan: Offset,
        zoom: Float,
    ) {
        val next = (scale * zoom).coerceIn(fitScale, fitScale * MAX_ZOOM)
        val k = next / scale
        offsetX = centroid.x - (centroid.x - offsetX) * k + pan.x
        offsetY = centroid.y - (centroid.y - offsetY) * k + pan.y
        scale = next
    }

    private companion object {
        const val MAX_ZOOM = 12f
    }
}

/** One-finger gestures on the stage, in video px. Two fingers zoom and pan instead (and cancel a one-finger one). */
interface StageGestures {
    fun onPress(video: Offset)

    fun onMove(video: Offset)

    /** [moved]: the finger went past the touch slop; [heldMs]: how long it was down. */
    fun onRelease(
        video: Offset,
        moved: Boolean,
        heldMs: Long,
    )

    /** A second finger came down: undo what the press and moves did. */
    fun onCancel()
}

/**
 * The video frame on a zoomable stage, with [overlay] drawn on top (in screen px; use [StageView.toScreen]). The
 * overlay redraws whenever the state it reads changes.
 */
@Composable
fun VideoStage(
    bitmap: Bitmap?,
    view: StageView,
    gestures: StageGestures,
    modifier: Modifier = Modifier,
    overlay: DrawScope.() -> Unit,
) {
    val current by rememberUpdatedState(gestures)
    val image = bitmap?.asImageBitmap()
    Canvas(
        modifier
            .fillMaxSize()
            .onSizeChanged { size: IntSize ->
                view.stageSize = Size(size.width.toFloat(), size.height.toFloat())
                view.refit()
            }.pointerInput(Unit) {
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downAt = down.uptimeMillis
                    var multi = false
                    var moved = false
                    var last = down.position
                    current.onPress(view.toVideo(down.position))
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) {
                                if (!multi) {
                                    val up = event.changes.firstOrNull()
                                    current.onRelease(view.toVideo(up?.position ?: last), moved, (up?.uptimeMillis ?: downAt) - downAt)
                                }
                                break
                            }
                            if (pressed.size >= 2) {
                                if (!multi) current.onCancel()
                                multi = true
                                view.transform(event.calculateCentroid(), event.calculatePan(), event.calculateZoom())
                                event.changes.forEach { it.consume() }
                            } else if (!multi) {
                                val p = pressed[0].position
                                if ((p - down.position).getDistance() > slop) moved = true
                                last = p
                                current.onMove(view.toVideo(p))
                                pressed[0].consume()
                            }
                        }
                    } catch (e: CancellationException) {
                        if (!multi) current.onCancel() // the gesture was taken away (e.g. the screen changed)
                        throw e
                    }
                }
            },
    ) {
        drawRect(Color.Black)
        if (image != null) {
            drawImage(
                image,
                dstOffset = IntOffset(view.offsetX.roundToInt(), view.offsetY.roundToInt()),
                dstSize = IntSize(max(1, (image.width * view.scale).roundToInt()), max(1, (image.height * view.scale).roundToInt())),
            )
        }
        overlay()
    }
}
