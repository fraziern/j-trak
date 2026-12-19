package dev.jtrack.core.track

import dev.jtrack.core.detect.Box
import dev.jtrack.core.detect.Detection

/** Whether a point is inside a zone (unmirrored video pixels). Port of `src/track/zoneFilter.ts`. */
fun inZone(
    zone: Box,
    xPx: Double,
    yPx: Double,
): Boolean = xPx >= zone.x1 && xPx <= zone.x2 && yPx >= zone.y1 && yPx <= zone.y2

/** The detections whose box center is in the zone; all of them when there is no zone. */
fun detectionsInZone(
    zone: Box?,
    detections: List<Detection>,
): List<Detection> {
    if (zone == null) return detections
    return detections.filter { d -> inZone(zone, (d.box.x1 + d.box.x2) / 2, (d.box.y1 + d.box.y2) / 2) }
}
