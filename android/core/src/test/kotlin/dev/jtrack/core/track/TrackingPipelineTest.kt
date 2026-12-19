package dev.jtrack.core.track

import dev.jtrack.core.detect.Box
import dev.jtrack.core.synth.CascadeOptions
import dev.jtrack.core.synth.ObserveOptions
import dev.jtrack.core.synth.generateCascade
import dev.jtrack.core.synth.observe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Port of `src/track/trackingPipeline.test.ts`. */
class TrackingPipelineTest {
    private val cascade = generateCascade(CascadeOptions(durationSec = 8.0, fps = 60.0))
    private val boxes = observe(cascade.frames, ObserveOptions(noiseSigmaPx = 0.0, dropProb = 0.0, seed = 1))
    private val everywhere = Box(-1e4, -1e4, 1e4, 1e4)
    private val nowhere = Box(-2.0, -2.0, -1.0, -1.0)
    private val meta = TrackLogMeta("x", 640, 0, "test", "ball-416", 416, "android-cpu")

    /** Feeds the cascade through, each frame's boxes right after it. */
    private fun play(
        pipeline: TrackingPipeline,
        heightPx: Double = 0.0,
    ): List<Peak> =
        cascade.frames.flatMapIndexed { i, f ->
            val peaks = pipeline.frame(f.tSec, heightPx)
            pipeline.detections(f.tSec, boxes[i])
            peaks
        }

    private fun setup(zone: () -> Box? = { null }) = TrackingPipeline(expectedBalls = 3, zone = zone)

    private fun count(
        pipeline: TrackingPipeline,
        kind: String,
    ) = Regex("\"k\":\"$kind\"").findAll(pipeline.savedLogJson(meta)).count()

    @Test
    fun findsThePeaksOfACascadeAndLogsWhatItSaw() {
        val pipeline = setup()
        val peaks = play(pipeline)
        val inside = cascade.peaks.filter { it.tSec > 2 && it.tSec < 7 }
        for (p in inside) assertEquals(1, peaks.count { abs(it.tSec - p.tSec) < 0.05 })
        assertEquals(cascade.frames.size, count(pipeline, "f"))
        assertEquals(cascade.frames.size, count(pipeline, "d"))
        assertEquals(cascade.frames.last().tSec, pipeline.frameSec, 0.0)
        assertTrue(pipeline.ringError.meanPx < 20)
    }

    @Test
    fun keepsBoxesOutsideTheZoneFromTheTrackerButNotFromTheLog() {
        val pipeline = setup { nowhere }
        assertEquals(emptyList<Peak>(), play(pipeline))
        assertEquals(emptyList<Track>(), pipeline.tracker.tracks)
        assertEquals(boxes.flatten().size, pipeline.zoneDroppedBoxes)
        assertTrue(pipeline.savedLogJson(meta).contains("""{"k":"d","now":0,"t":0,"boxes":[["""))
        assertEquals(1, count(pipeline, "z"))
    }

    @Test
    fun countsTheBlobsItDropsAndTheSearchesThatFoundTheirBall() {
        var zone = everywhere
        val pipeline = setup { zone }
        play(pipeline)
        val blob = Blob(100.0, 100.0, 20)
        pipeline.blobs(pipeline.frameSec, listOf(RoiResult(1, blob)), 3.0)
        assertEquals(0, pipeline.zoneDroppedBlobs)
        assertEquals(1.0, pipeline.roiHitRate.value, 0.0)
        assertEquals(3.0, pipeline.roiWorkerMs.value, 0.0)
        zone = nowhere
        pipeline.blobs(pipeline.frameSec, listOf(RoiResult(1, blob)), 3.0)
        assertEquals(1, pipeline.zoneDroppedBlobs)
        pipeline.blobs(pipeline.frameSec, listOf(RoiResult(1, null)), 3.0)
        assertEquals(1, pipeline.zoneDroppedBlobs)
        assertTrue(pipeline.roiHitRate.value < 1)
        assertEquals(3, count(pipeline, "b"))
    }

    @Test
    fun forgetsTheTracksAtASeekAndItsCountsButGoesOnWithNewIds() {
        val pipeline = setup { everywhere }
        play(pipeline)
        val nextTrackId = pipeline.tracker.nextTrackId
        pipeline.discontinuity(0.0)
        assertEquals(emptyList<Track>(), pipeline.tracker.tracks)
        assertEquals(nextTrackId, pipeline.tracker.nextTrackId)
        assertEquals(0, pipeline.zoneDroppedBoxes)
        assertTrue(pipeline.ringError.meanPx.isNaN())
        assertEquals(1, count(pipeline, "n"))
        assertTrue(pipeline.savedLogJson(meta).contains("""{"k":"n","t":0,"what":"discontinuity"}"""))
    }

    @Test
    fun setsItselfUpForTheFrameSizeWithoutReusingAnId() {
        val pipeline = setup()
        val before = pipeline.savedLogJson(meta)
        assertTrue(before.contains(""""heightPx":0,"options":{},"""))
        play(pipeline, 480.0)
        val nextTrackId = pipeline.tracker.nextTrackId
        assertTrue(nextTrackId > 1)
        pipeline.frame(100.0, 1080.0)
        assertEquals(1080.0, pipeline.frameHeightPx, 0.0)
        assertEquals(nextTrackId, pipeline.tracker.nextTrackId)
        assertEquals(10.0 * 1080, pipeline.tracker.gravityPxPerS2, 0.0)
        assertTrue(pipeline.savedLogJson(meta).contains(""""heightPx":1080,"options":{"gatePx":"""))
    }

    @Test
    fun startsTheGravityOverForAnotherSource() {
        val frameHeightPx = 480.0
        val pipeline =
            TrackingPipeline(
                expectedBalls = 3,
                // near the cascade's 2400
                adjustTrackerOptions = { it.copy(filter = it.filter.copy(gPxPerS2 = 3000.0)) },
                zone = { null },
            )
        pipeline.frame(-1.0, frameHeightPx)
        val startG = pipeline.tracker.gravityPxPerS2
        play(pipeline, frameHeightPx)
        assertTrue(pipeline.tracker.gravityFitCount > 0)
        pipeline.discontinuity(0.0)
        assertTrue(pipeline.tracker.gravityFitCount > 0)
        pipeline.reset()
        assertEquals(0, pipeline.tracker.gravityFitCount)
        assertEquals(startG, pipeline.tracker.gravityPxPerS2, 0.0)
    }
}
