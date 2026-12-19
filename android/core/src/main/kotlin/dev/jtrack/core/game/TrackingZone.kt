package dev.jtrack.core.game

import kotlin.math.max
import kotlin.math.min

/**
 * The tracking zone: the pattern box grown by margins. Port of `src/game/trackingZone.ts` (without the web's `?zone=`
 * URL parameter). Detections and color-search blobs outside it are kept from the tracker, so lamps and other lit things
 * far from the pattern cannot start or pull a track. Pure; unmirrored video pixels.
 */
data class ZoneMargins(
    /** Added left and right, in box widths. */
    val side: Double,
    /** Added above, in box heights. */
    val top: Double,
    /** Added below, in box heights: hands and catches are often under the box. */
    val bottom: Double,
)

/**
 * On the clips with dumped detections (boxes sized from their throws), labeled balls got at most 0.40 widths beyond the
 * sides, 0.39 heights above and 1.18 heights below. Live, a ball got to 7 px inside a side margin of 0.5, so the sides
 * have 0.6.
 */
val defaultZoneMargins = ZoneMargins(side = 0.6, top = 0.75, bottom = 1.5)

/** The zone around [box]. It may reach past the frame, which does no harm. */
fun trackingZone(
    box: PatternBox,
    margins: ZoneMargins = defaultZoneMargins,
): PatternBox {
    val widthPx = box.x2 - box.x1
    val heightPx = box.y2 - box.y1
    return PatternBox(
        box.x1 - margins.side * widthPx,
        box.y1 - margins.top * heightPx,
        box.x2 + margins.side * widthPx,
        box.y2 + margins.bottom * heightPx,
    )
}

/** Room kept around a target circle's center, in radii: throws at it land around it, not only in it. */
private const val TARGET_REACH_RADII = 3

/**
 * The zone the tracker listens in now, or null for everywhere: with the zone switched off ([margins] null), without a
 * box, and between rounds ([inRound] false), where the juggler may be somewhere new and the throws define the next
 * box. It stretches to take in the [targets], which can be dragged away from the box: a throw at a target must not be
 * ignored.
 */
fun activeZone(
    margins: ZoneMargins?,
    box: PatternBox?,
    inRound: Boolean,
    targets: TargetPair?,
): PatternBox? {
    if (margins == null || box == null || !inRound) return null
    val zone = trackingZone(box, margins)
    var x1 = zone.x1
    var x2 = zone.x2
    var y1 = zone.y1
    var y2 = zone.y2
    for (c in if (targets == null) emptyList() else listOf(targets.left, targets.right)) {
        val reachPx = TARGET_REACH_RADII * c.radiusPx
        x1 = min(x1, c.xPx - reachPx)
        x2 = max(x2, c.xPx + reachPx)
        y1 = min(y1, c.yPx - reachPx)
        y2 = max(y2, c.yPx + reachPx)
    }
    return PatternBox(x1, y1, x2, y2)
}
