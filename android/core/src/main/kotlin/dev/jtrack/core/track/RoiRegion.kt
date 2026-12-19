package dev.jtrack.core.track

/** What the ROI color search needs to know about one region (see `TrackManager.roiRequests`). */
data class RoiRegion(
    val id: Int,
    /** The center of the region: the filter's position at that frame. */
    val xPx: Double,
    val yPx: Double,
    /** Half the side of the region to read. */
    val halfPx: Double,
    /** Radius of the ball-sized window for the blob finder. */
    val windowRadiusPx: Double,
    /** The track's learned hue. */
    val hueDeg: Double,
)

/** The color search's answer for one region: the blob found for track [id], or null when it found none. */
data class RoiResult(
    val id: Int,
    val blob: Blob?,
)
