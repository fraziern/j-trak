package dev.jtrack.core.detect

import kotlin.math.max
import kotlin.math.min

fun area(box: Box): Double = max(0.0, box.x2 - box.x1) * max(0.0, box.y2 - box.y1)

/** Intersection over union; 0 for disjoint or empty boxes. */
fun iou(
    a: Box,
    b: Box,
): Double {
    val w = min(a.x2, b.x2) - max(a.x1, b.x1)
    val h = min(a.y2, b.y2) - max(a.y1, b.y1)
    if (w <= 0 || h <= 0) return 0.0
    val inter = w * h
    val union = area(a) + area(b) - inter
    return if (union > 0) inter / union else 0.0
}

/**
 * Greedy non-maximum suppression: keeps the best-scoring box and drops others overlapping a kept box by more than
 * [iouThreshold], per class or ([acrossClasses]) whatever their class. Sorted by score (stable, like JS).
 */
fun nms(
    detections: List<Detection>,
    iouThreshold: Double,
    maxOut: Int = Int.MAX_VALUE,
    acrossClasses: Boolean = false,
): List<Detection> {
    val kept = ArrayList<Detection>()
    for (det in detections.sortedByDescending { it.score }) {
        if (kept.size >= maxOut) break
        val suppressed =
            kept.any { (acrossClasses || it.classId == det.classId) && iou(it.box, det.box) > iouThreshold }
        if (!suppressed) kept.add(det)
    }
    return kept
}
