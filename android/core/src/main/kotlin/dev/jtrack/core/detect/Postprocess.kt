package dev.jtrack.core.detect

import kotlin.math.max
import kotlin.math.min

data class PostprocessOptions(
    val minScore: Double = 0.25,
    val classIds: Set<Int>? = null,
    /** Per-class NMS overlap threshold (raw layout; end-to-end has NMS built in). */
    val iouThreshold: Double = 0.7,
    val maxDetections: Int = 300,
    /** Also merge overlapping boxes of different classes, keeping the best (one ball named two colors is one ball). */
    val mergeAcrossClasses: Boolean = false,
    /** Overlap threshold for [mergeAcrossClasses]: looser than [iouThreshold], see the web `postprocess.ts`. */
    val mergeIouThreshold: Double = 0.5,
)

/** Ultralytics' predict defaults, plus our cross-class merge; set classIds per use. */
val defaultPostprocess = PostprocessOptions()

private fun clampBox(
    box: Box,
    widthPx: Double,
    heightPx: Double,
): Box {
    fun clamp(
        v: Double,
        maxV: Double,
    ) = min(max(v, 0.0), maxV)
    return Box(clamp(box.x1, widthPx), clamp(box.y1, heightPx), clamp(box.x2, widthPx), clamp(box.y2, heightPx))
}

/**
 * Model output to detections in source (unmirrored video) pixels: decode either layout, NMS if raw, undo the
 * letterbox, clamp to the frame, and drop boxes with no area left. Port of `src/detect/postprocess.ts`; NMS runs on
 * the clamped video-pixel boxes there too.
 */
fun postprocess(
    data: FloatArray,
    dims: IntArray,
    lb: Letterbox,
    sourceWidthPx: Int,
    sourceHeightPx: Int,
    opts: PostprocessOptions = defaultPostprocess,
): List<Detection> {
    val raw = detectLayout(dims) == OutputLayout.RAW
    val decodeOpts = DecodeOptions(opts.minScore, opts.classIds)
    val decoded = if (raw) decodeRaw(data, dims, decodeOpts) else decodeEnd2End(data, dims, decodeOpts)
    // Map to the frame first and drop boxes that lie only in the padding.
    val inFrame = ArrayList<Detection>()
    for (det in decoded) {
        val box = clampBox(inputToSource(det.box, lb), sourceWidthPx.toDouble(), sourceHeightPx.toDouble())
        if (box.x2 > box.x1 && box.y2 > box.y1) inFrame.add(det.copy(box = box))
    }
    var kept: List<Detection> = if (raw) nms(inFrame, opts.iouThreshold) else inFrame
    if (opts.mergeAcrossClasses) kept = nms(kept, opts.mergeIouThreshold, Int.MAX_VALUE, true)
    return kept.sortedByDescending { it.score }.take(opts.maxDetections)
}
