package dev.jtrack.core.track

/** Where the color search's pixels come from (the worker's canvas, or a test image). */
interface RoiSource {
    /** The piece of the frame around a region (clipped to the frame; 0 x 0 if it is outside). */
    fun read(region: RoiRegion): RoiImage
}

/**
 * The ROI color search of one frame: for each region a track asked for, read that piece of the frame and find the
 * ball by its color. Port of `searchRegions` in `roiSearch.ts`. Pure but for the [RoiSource].
 */
fun searchRegions(
    source: RoiSource,
    regions: List<RoiRegion>,
    opts: BlobOptions = BlobOptions(),
): List<RoiResult> =
    regions.map { r ->
        RoiResult(
            r.id,
            findBlob(source.read(r), r.hueDeg, r.xPx, r.yPx, opts.copy(windowRadiusPx = r.windowRadiusPx)),
        )
    }
