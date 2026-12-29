package dev.jtrack.app.ui.dashboard

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import dev.jtrack.core.game.Arc
import dev.jtrack.core.game.ArcDirection
import dev.jtrack.core.game.CropRect
import dev.jtrack.core.game.DOT_POP_MS
import dev.jtrack.core.game.DotSchedule
import dev.jtrack.core.game.Pt
import dev.jtrack.core.game.Rgb
import dev.jtrack.core.game.RoundDetail
import dev.jtrack.core.game.RoundThrow
import dev.jtrack.core.game.Side
import dev.jtrack.core.game.arcPointsInFrame
import dev.jtrack.core.game.cropRect
import dev.jtrack.core.game.displayCrop
import dev.jtrack.core.game.dotSchedule
import dev.jtrack.core.game.formatClock
import dev.jtrack.core.game.offsetText
import dev.jtrack.core.game.screenDirection
import dev.jtrack.core.game.screenSide
import dev.jtrack.core.game.smoothPath
import dev.jtrack.core.game.timeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.hypot

/** What the picture shows: a dot for each peak, or the arc of each throw. */
enum class ScatterView { PEAKS, TRAILS }

/** The arcs' two colors, by the direction they travel on screen (the web's cyan and orange). */
val ArcRightColor = Color(0xFF22D3EE)
val ArcLeftColor = Color(0xFFFB923C)

fun Rgb.toColor() = Color(r, g, b)

private const val STILL_DIM = 0.45f
private const val DOT_FRAC = 0.007f
private const val PIN_FRAC = 0.0025f
private const val STROKE_FRAC = 0.004f
private const val TARGET_STROKE_FRAC = 0.003f
private const val SMOOTH_STEPS = 3
private const val PICK_RADIUS_PX = 56f

/** An added dot pops in from this many times its size, and clear, to its own (over [DOT_POP_MS]). */
private const val DOT_POP_SCALE = 1.8f

/** The still of a round, decoded off the main thread; null while it loads or when the round has none. */
@Composable
fun rememberStill(url: String?): ImageBitmap? =
    produceState<ImageBitmap?>(null, url) {
        value =
            if (url == null || !url.startsWith("data:image/")) {
                null
            } else {
                withContext(Dispatchers.Default) {
                    val bytes = Base64.decode(url.substringAfter(','), Base64.DEFAULT)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }
            }
    }.value

/** What a tap on the plot picked: a throw, or the arc of one. */
sealed interface Picked {
    data class Throw(
        val item: RoundThrow,
    ) : Picked

    data class OfArc(
        val arc: Arc,
    ) : Picked
}

/** The words of a tooltip, as the web's: the time, the side or direction, the outcome and the offset. */
fun pickedText(
    picked: Picked,
    mirrored: Boolean,
): String =
    when (picked) {
        is Picked.Throw -> {
            val t = picked.item
            val side = if (screenSide(t.side, mirrored) == Side.LEFT) "left" else "right"
            val outcome = if (t.hit) "hit ${t.score}" else "miss"
            "${formatClock(kotlin.math.floor(t.tSec))} · $side · $outcome · ${offsetText(t, screenSide(Side.LEFT, mirrored))}"
        }
        is Picked.OfArc -> {
            val direction = screenDirection(picked.arc.direction, mirrored)
            val words = if (direction == ArcDirection.LTR) "left to right" else "right to left"
            "${formatClock(kotlin.math.floor(picked.arc.peak.tSec))} · $words"
        }
    }

fun arcColor(
    arc: Arc,
    mirrored: Boolean,
): Color = if (screenDirection(arc.direction, mirrored) == ArcDirection.LTR) ArcRightColor else ArcLeftColor

/**
 * Every peak of the round on its dimmed still, colored by when it happened, or every counted throw's arc. Everything
 * stays in unmirrored video pixels; mirroring is one transform on the drawing (as the web's SVG group has).
 * It is as large as fits in [space], with the crop in the shape of that space, so nothing of it is out of sight.
 * [onDotsMs] hears how many ms the peaks have been coming in, and infinity once they are in or no longer shown.
 */
@Composable
fun PeaksPlot(
    detail: RoundDetail,
    view: ScatterView,
    picked: Picked?,
    onPick: (Picked?) -> Unit,
    space: DpSize,
    modifier: Modifier = Modifier,
    onDotsMs: (Double) -> Unit = {},
) {
    val still = rememberStill(detail.stillUrl)
    val w = detail.frameWidthPx
    val h = detail.frameHeightPx
    val trails = view == ScatterView.TRAILS
    val crop =
        remember(detail, view, space) {
            val inFrame = if (trails) arcPointsInFrame(detail.arcs, w, h) else emptyList()
            val points = if (inFrame.isNotEmpty()) inFrame else detail.throws.map { Pt(it.xPx, it.yPx) }
            cropRect(points, detail.targets, w, h, aspect = (space.width / space.height).toDouble())
        }
    val shown = displayCrop(crop, w, detail.mirrored)
    var size by remember { mutableStateOf(IntSize.Zero) }
    // The peaks in time order and when each is added: a pair (left and right) at a time, all in within 10 s.
    val dots = remember(detail) { detail.throws.sortedBy { it.tSec } }
    val schedule = remember(dots) { dotSchedule(dots) }
    // Milliseconds since the dots began to come in. Read only in the draw phase, so the animation redraws the canvas
    // without recomposing. Zero animator scale (Remove animations) skips it.
    val elapsedMs = remember(detail, view) { Animatable(0f) }
    LaunchedEffect(elapsedMs) {
        val endMs = schedule.endMs.toFloat()
        try {
            elapsedMs.animateTo(endMs, tween(endMs.toInt(), easing = LinearEasing)) { onDotsMs(value.toDouble()) }
        } finally {
            onDotsMs(Double.POSITIVE_INFINITY)
        }
    }
    Canvas(
        modifier
            .sizeIn(maxWidth = space.width, maxHeight = space.height)
            .aspectRatio((crop.widthPx / crop.heightPx).toFloat())
            .clipToBounds()
            .pointerInput(detail, view, shown) {
                detectTapGestures { tap -> onPick(pick(detail, view, shown, size, tap)) }
            },
    ) {
        size = IntSize(this.size.width.toInt(), this.size.height.toInt())
        val scale = (this.size.width / shown.widthPx).toFloat()
        withTransform({
            scale(scale, scale, Offset.Zero)
            translate((-shown.xPx).toFloat(), (-shown.yPx).toFloat())
            if (detail.mirrored) {
                translate(w.toFloat(), 0f)
                scale(-1f, 1f, Offset.Zero)
            }
        }) {
            drawFrame(detail, view, crop, still, picked, dots, schedule, elapsedMs.value)
        }
    }
}

/** Draws in unmirrored frame pixels; the caller has set up the crop, scale and mirror. */
private fun DrawScope.drawFrame(
    detail: RoundDetail,
    view: ScatterView,
    crop: CropRect,
    still: ImageBitmap?,
    picked: Picked?,
    dots: List<RoundThrow>,
    schedule: DotSchedule,
    elapsedMs: Float,
) {
    val w = detail.frameWidthPx.toFloat()
    val h = detail.frameHeightPx.toFloat()
    drawRect(
        Color(0xFF14141A),
        size =
            androidx.compose.ui.geometry
                .Size(w, h),
    )
    still?.let {
        drawImage(
            it,
            dstSize =
                androidx.compose.ui.unit
                    .IntSize(w.toInt(), h.toInt()),
            alpha = STILL_DIM,
        )
    }
    val unit = crop.widthPx.toFloat()
    detail.targets?.let { t ->
        val centerX = ((t.left.xPx + t.right.xPx) / 2).toFloat()
        drawLine(Color(0x55FFFFFF), Offset(centerX, 0f), Offset(centerX, h), strokeWidth = unit * PIN_FRAC)
    }
    if (view == ScatterView.TRAILS) {
        for (arc in detail.arcs) drawArc(arc, arcColor(arc, detail.mirrored), unit * STROKE_FRAC)
    } else {
        val endSec = detail.endSec
        // Oldest first, so later throws lie on top.
        for ((i, t) in dots.withIndex()) {
            val grown = schedule.grown(i, elapsedMs.toDouble()).toFloat()
            if (grown == 0f) continue // not added yet
            val radius = unit * DOT_FRAC * (DOT_POP_SCALE - (DOT_POP_SCALE - 1f) * grown)
            drawCircle(timeColor(t.tSec / endSec).toColor(), radius, Offset(t.xPx.toFloat(), t.yPx.toFloat()), alpha = grown)
        }
    }
    detail.targets?.let { t ->
        for (c in listOf(t.left, t.right)) {
            val center = Offset(c.xPx.toFloat(), c.yPx.toFloat())
            drawCircle(Color.White, c.radiusPx.toFloat(), center, style = Stroke(unit * TARGET_STROKE_FRAC))
            drawCircle(Color.White, unit * PIN_FRAC, center)
        }
    }
    picked?.let { drawPicked(it, unit) }
}

private fun DrawScope.drawArc(
    arc: Arc,
    color: Color,
    width: Float,
) {
    val points = smoothPath(arc.points, SMOOTH_STEPS)
    if (points.size < 2) return
    val path = Path()
    points.forEachIndexed { i, p ->
        if (i == 0) path.moveTo(p.xPx.toFloat(), p.yPx.toFloat()) else path.lineTo(p.xPx.toFloat(), p.yPx.toFloat())
    }
    drawPath(path, color, alpha = 0.85f, style = Stroke(width))
}

private fun DrawScope.drawPicked(
    picked: Picked,
    unit: Float,
) {
    when (picked) {
        is Picked.Throw ->
            drawCircle(
                Color.White,
                unit * DOT_FRAC * 2.2f,
                Offset(picked.item.xPx.toFloat(), picked.item.yPx.toFloat()),
                style =
                    Stroke(
                        unit * PIN_FRAC,
                    ),
            )
        is Picked.OfArc -> drawArc(picked.arc, Color.White, unit * STROKE_FRAC * 2)
    }
}

/** The throw (or arc) nearest a tap, if one lies within reach; null for a tap on empty picture. */
private fun pick(
    detail: RoundDetail,
    view: ScatterView,
    shown: CropRect,
    size: IntSize,
    tap: Offset,
): Picked? {
    if (size.width == 0) return null
    val scale = size.width / shown.widthPx
    val w = detail.frameWidthPx

    fun toScreen(
        x: Double,
        y: Double,
    ): Offset {
        val unmirrored = if (detail.mirrored) w - x else x
        return Offset(((unmirrored - shown.xPx) * scale).toFloat(), ((y - shown.yPx) * scale).toFloat())
    }

    fun far(
        x: Double,
        y: Double,
    ): Float {
        val p = toScreen(x, y)
        return hypot(p.x - tap.x, p.y - tap.y)
    }
    return if (view == ScatterView.PEAKS) {
        detail.throws
            .minByOrNull { far(it.xPx, it.yPx) }
            ?.takeIf { far(it.xPx, it.yPx) <= PICK_RADIUS_PX }
            ?.let { Picked.Throw(it) }
    } else {
        // An arc is picked by its nearest point
        detail.arcs
            .minByOrNull { a -> a.points.minOf { far(it.xPx, it.yPx) } }
            ?.takeIf { a -> a.points.minOf { far(it.xPx, it.yPx) } <= PICK_RADIUS_PX }
            ?.let { Picked.OfArc(it) }
    }
}
