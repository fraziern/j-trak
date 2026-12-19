package dev.jtrack.core.track

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

private const val FRAME = 1 / 60.0

private fun noGravity(
    gatePx: Double = 60.0,
    accelSigmaPxPerS2: Double = 100.0,
) = TrackManagerOptions(
    filter = GravityKalmanOptions(gPxPerS2 = 0.0, accelSigmaPxPerS2 = accelSigmaPxPerS2),
    gatePx = gatePx,
)

private fun TrackManager.activeId(): Int? = tracks.firstOrNull { it.status == TrackStatus.ACTIVE }?.id

class TrackManagerBlobTest {
    /** A ball that moves right 20 px per frame, then turns downward at frame 12 (no gravity). */
    private fun truthAt(i: Int): Pair<Double, Double> =
        when {
            i <= 12 -> Pair(100.0 + 20 * i, 300.0)
            else -> Pair(340.0, 300.0 + 20 * (i - 12))
        }

    /** Runs 24 frames; blobs for frame i are applied at frame i + blobLag, detections at i + detLag. */
    private fun run(
        blobLag: Int?,
        detLag: Int?,
    ): Double {
        val m = TrackManager(noGravity(gatePx = 80.0))
        var worst = 0.0
        for (i in 0 until 24) {
            m.advance(at(i))
            val id = m.activeId()
            val jb = if (blobLag == null) -1 else i - blobLag
            if (id != null && jb >= 6) m.applyBlob(id, truthAt(jb).first, truthAt(jb).second, at(jb))
            val jd = if (detLag == null) -1 else i - detLag
            if (jd >= 0 && jd % 2 == 0) m.ingest(at(jd), listOf(det(truthAt(jd).first, truthAt(jd).second)))
            val t = m.tracks.firstOrNull { it.status == TrackStatus.ACTIVE }
            if (t != null && i >= 16) {
                worst = max(worst, hypot(t.xPx - truthAt(i).first, t.yPx - truthAt(i).second))
            }
        }
        return worst
    }

    @Test
    fun `a track with a blob every frame follows a turn that the detector alone is late for`() {
        assertTrue(run(0, 3) < 5)
        assertTrue(run(null, 3) > run(0, 3))
    }

    @Test
    fun `blobs that arrive 3 frames late are applied at their own frame and still follow the turn`() {
        assertTrue(run(3, 3) < 8)
        assertTrue(run(3, null) < 8)
    }

    private fun accelAt(i: Int): Double = 100.0 + 5 * i + 0.5 * i * i

    @Test
    fun `a late detection replays the per-frame blob updates made since its frame`() {
        val m = TrackManager(noGravity(accelSigmaPxPerS2 = 4000.0))
        var worst = 0.0
        for (i in 0 until 40) {
            m.advance(at(i))
            val id = m.activeId()
            if (id != null) m.applyBlob(id, accelAt(i), 300.0, at(i))
            val j = i - 3
            if (j >= 0 && j % 2 == 0) m.ingest(at(j), listOf(det(accelAt(j), 300.0)))
            val t = m.tracks.firstOrNull { it.status == TrackStatus.ACTIVE }
            if (t != null && i >= 20) worst = max(worst, abs(t.xPx - accelAt(i)))
        }
        assertTrue(worst < 2)
    }

    @Test
    fun `a late blob keeps the detection that was applied to the same frame`() {
        fun run(withDetections: Boolean): Double {
            val m = TrackManager(noGravity(accelSigmaPxPerS2 = 4000.0))
            var worst = 0.0
            for (i in 0 until 40) {
                m.advance(at(i))
                val id = m.activeId()
                val jd = i - 1
                if (jd >= 0 && (withDetections || i < 6)) m.ingest(at(jd), listOf(det(accelAt(jd), 300.0)))
                val jb = i - 4
                if (id != null && jb >= 0) m.applyBlob(id, accelAt(jb), 300.0, at(jb))
                val t = m.tracks.firstOrNull { it.status == TrackStatus.ACTIVE }
                if (t != null && i >= 20) worst = max(worst, abs(t.xPx - accelAt(i)))
            }
            return worst
        }
        assertTrue(run(true) < 4)
        assertTrue(run(true) < run(false))
    }

    @Test
    fun `ignores a blob for a track that is not active`() {
        val m = TrackManager()
        m.advance(0.0)
        m.applyBlob(99, 10.0, 10.0, 0.0)
        assertEquals(0, m.tracks.size)
    }

    @Test
    fun `drops a blob for a frame older than any history the track has`() {
        val m = TrackManager(noGravity())
        for (i in 0 until 12) m.step(at(i), listOf(det(100, 300))) // at rest
        val id = m.tracks[0].id
        m.applyBlob(id, 140.0, 300.0, -FRAME) // before the first frame it was advanced to
        assertEquals(100.0, m.tracks[0].xPx, 0.5)
    }

    /** A track at rest that a detection then restarts at 140 px, in frame 12. */
    private fun restartedTrack(): Pair<TrackManager, Int> {
        val m = TrackManager(noGravity())
        for (i in 0 until 12) m.step(at(i), listOf(det(100, 300)))
        m.step(at(12), listOf(det(140, 300))) // 40 px off the model: a restart
        return Pair(m, m.tracks[0].id)
    }

    @Test
    fun `after a restart a blob for a frame before it is dropped`() {
        val (m, id) = restartedTrack()
        assertEquals(140.0, m.tracks[0].xPx, 0.5)
        m.applyBlob(id, 100.0, 300.0, at(11)) // the old path: the restart cleared that history
        assertEquals(140.0, m.tracks[0].xPx, 0.5)
    }

    @Test
    fun `after a restart a blob for the restart frame itself still applies`() {
        val (m, id) = restartedTrack()
        m.applyBlob(id, 146.0, 300.0, at(12))
        val x = m.tracks[0].xPx
        assertTrue(x > 141)
        assertTrue(x < 147)
    }

    @Test
    fun `a far blob older than the last measurement does not restart the track`() {
        val m = TrackManager(noGravity())
        for (i in 0 until 13) m.step(at(i), listOf(det(100, 300))) // at rest, last measured in frame 12
        val id = m.tracks[0].id
        m.applyBlob(id, 160.0, 300.0, at(10)) // 60 px off the path, older than frame 12
        assertEquals(100.0, m.tracks[0].xPx, 0.5)
    }

    /** A track at rest at x = 100 for 13 frames; counts the restarts a measurement 30 px off causes. */
    private fun restartsAfter(
        opts: TrackManagerOptions,
        viaBlob: Boolean,
        offPx: Int = 30,
    ): Int {
        var restarts = 0
        val m =
            TrackManager(
                opts.copy(
                    filter = GravityKalmanOptions(gPxPerS2 = 0.0),
                    onEvent = { e -> if (e is TrackEvent.Restart) restarts++ },
                ),
            )
        for (i in 0 until 13) m.step(at(i), listOf(det(100, 300)))
        restarts = 0
        val id = m.tracks[0].id
        m.advance(at(13))
        if (viaBlob) m.applyBlob(id, 100.0 + offPx, 300.0, at(13)) else m.ingest(at(13), listOf(det(100 + offPx, 300)))
        return restarts
    }

    @Test
    fun `restarts on a jump bigger than the radius and than the filter can explain`() {
        assertEquals(1, restartsAfter(TrackManagerOptions(restartSigmas = 3.0), true))
        assertEquals(1, restartsAfter(TrackManagerOptions(restartSigmas = 3.0), false))
    }

    @Test
    fun `absorbs a jump over the radius that is within the expected spread`() {
        assertEquals(0, restartsAfter(TrackManagerOptions(restartSigmas = 1000.0), true))
        assertEquals(0, restartsAfter(TrackManagerOptions(restartSigmas = 1000.0), false))
    }

    @Test
    fun `restartSigmas 0 leaves the radius alone to decide`() {
        assertEquals(1, restartsAfter(TrackManagerOptions(restartSigmas = 0.0), true))
        assertEquals(0, restartsAfter(TrackManagerOptions(restartSigmas = 0.0), true, 8))
    }

    @Test
    fun `has its own radius for blobs`() {
        val opts = TrackManagerOptions(resetRadiusPx = 12.0, blobResetRadiusPx = 45.0)
        assertEquals(0, restartsAfter(opts, true))
        assertEquals(1, restartsAfter(opts, false))
    }

    @Test
    fun `rejects a negative number of sigmas and a non-positive blob radius`() {
        assertTrue(rejects { TrackManager(TrackManagerOptions(restartSigmas = -1.0)) })
        assertTrue(rejects { TrackManager(TrackManagerOptions(blobResetRadiusPx = 0.0)) })
    }

    @Test
    fun `advancing twice to the same time does not break a later measurement`() {
        val m = TrackManager(noGravity())
        for (i in 0 until 6) m.step(at(i), listOf(det(100, 300)))
        m.advance(at(5))
        val id = m.tracks[0].id
        m.applyBlob(id, 104.0, 300.0, at(5))
        val x = m.tracks[0].xPx
        assertTrue(x.isFinite())
        assertTrue(x > 100)
    }

    @Test
    fun `a track that only gets blobs is not dropped as coasting`() {
        val m = TrackManager(noGravity().copy(maxCoastSec = 0.2))
        for (i in 0 until 4) m.step(at(i), listOf(det(100 + 5 * i, 300)))
        val id = m.tracks[0].id
        assertTrue(id > 0)
        for (i in 4 until 40) {
            m.advance(at(i))
            m.applyBlob(id, 100.0 + 5 * i, 300.0, at(i))
        }
        assertEquals(listOf(TrackStatus.ACTIVE), m.tracks.map { it.status })
        assertTrue(m.tracks[0].coastSec < 0.05)
    }

    @Test
    fun `a blob far from any possible path is ignored and is not a sign the track is still seen`() {
        val m = TrackManager(noGravity().copy(coastTrailSec = 10.0, maxCoastSec = 0.5))
        for (i in 0 until 12) m.step(at(i), listOf(det(100, 300))) // a 20 px ball
        val id = m.tracks[0].id
        m.advance(at(13))
        m.applyBlob(id, 100.0, 900.0, at(13)) // 600 px away: another thing of the same color
        assertEquals(300.0, m.tracks[0].yPx, 0.5)
        for (i in 14 until 60) {
            m.advance(at(i))
            m.applyBlob(id, 100.0, 900.0, at(i))
        }
        assertEquals(0, m.tracks.count { it.status == TrackStatus.ACTIVE })
    }
}

class TrackManagerSpeedTest {
    private fun speedOpts(maxFlight: Double) =
        TrackManagerOptions(
            filter = GravityKalmanOptions(gPxPerS2 = 0.0),
            maxFlightSpeedPxPerS = maxFlight,
            resetRadiusPx = 5.0,
        )

    @Test
    fun `does not guess a velocity from two measurements too far apart to be one ball`() {
        val m = TrackManager(speedOpts(3000.0))
        for (i in 0 until 6) m.step(at(i), listOf(det(100 + 2 * i, 300))) // nearly at rest
        // The next detection is another ball 55 px away one frame later: 3300 px/s if it were the same.
        m.step(at(6), listOf(det(165, 300)))
        val t = m.tracks.first { it.status == TrackStatus.ACTIVE }
        assertEquals(165.0, t.xPx, 0.5)
        assertTrue(hypot(t.vxPxPerS, t.vyPxPerS) < 1)
    }

    @Test
    fun `still guesses the velocity when it is a possible one`() {
        val m = TrackManager(speedOpts(3000.0))
        for (i in 0 until 6) m.step(at(i), listOf(det(100 + 2 * i, 300)))
        m.step(at(6), listOf(det(145, 300))) // 35 px in a frame: 2100 px/s
        val t = m.tracks.first { it.status == TrackStatus.ACTIVE }
        assertTrue(t.vxPxPerS > 1000)
    }

    @Test
    fun `forgets the velocity of a track filtered to a speed no ball can have and keeps the track`() {
        val m =
            TrackManager(
                TrackManagerOptions(
                    filter = GravityKalmanOptions(gPxPerS2 = 0.0),
                    maxFlightSpeedPxPerS = 1000.0,
                    gatePx = 500.0,
                ),
            )
        for (i in 0 until 4) m.step(at(i), listOf(det(100, 300)))
        val id = m.activeId()
        assertTrue(id != null && id > 0)
        var worstAfterAdvance = 0.0
        for (i in 4 until 30) {
            m.advance(at(i))
            val t = m.tracks.first { it.status == TrackStatus.ACTIVE }
            worstAfterAdvance = max(worstAfterAdvance, hypot(t.vxPxPerS, t.vyPxPerS))
            assertEquals(id, t.id)
            m.ingest(at(i), listOf(det(100 + 40 * (i - 3), 300)))
        }
        assertTrue(worstAfterAdvance <= 1000 + 1e-6)
    }

    @Test
    fun `leaves a blob out when it would pull a just-restarted track to a speed no ball has`() {
        val m =
            TrackManager(
                TrackManagerOptions(
                    filter = GravityKalmanOptions(gPxPerS2 = 0.0),
                    maxFlightSpeedPxPerS = 1000.0,
                    resetRadiusPx = 20.0,
                ),
            )
        for (i in 0 until 12) m.step(at(i), listOf(det(100, 300)))
        m.step(at(12), listOf(det(140, 300))) // restart: too fast to guess a velocity, so none
        val id = m.tracks[0].id
        m.advance(at(13))
        m.applyBlob(id, 300.0, 300.0, at(13)) // 160 px in one frame
        val t = m.tracks[0]
        assertTrue(t.xPx < 200)
        assertTrue(hypot(t.vxPxPerS, t.vyPxPerS) < 1500)
    }

    @Test
    fun `a ball that fell out of the frame is dropped once it is predicted below maxYPx`() {
        val m =
            TrackManager(
                TrackManagerOptions(
                    filter = GravityKalmanOptions(gPxPerS2 = 2400.0),
                    maxYPx = 800.0,
                    maxCoastSec = 5.0,
                ),
            )
        for (i in 0 until 6) m.step(at(i), listOf(det(100, 700 + 2 * i)))
        assertEquals(1, m.tracks.size)
        var tSec = 6 / 60.0
        var i = 0
        while (i < 90 && m.tracks.isNotEmpty()) {
            m.advance(tSec)
            i++
            tSec += FRAME
        }
        assertEquals(0, m.tracks.size)
        assertTrue(tSec < 1.2)
    }

    @Test
    fun `stops drawing the guess after coastTrailSec and starts a gap when the ball is seen again`() {
        val m =
            TrackManager(
                TrackManagerOptions(
                    filter = GravityKalmanOptions(gPxPerS2 = 2400.0),
                    coastTrailSec = 0.1,
                    maxCoastSec = 1.0,
                ),
            )
        for (i in 0 until 6) m.step(at(i), listOf(det(100, 300)))
        for (i in 6 until 30) m.advance(at(i)) // unseen for 0.4 s
        val unseen = m.tracks[0].trail.filter { it.tSec > 6 / 60.0 + 0.1 + 1e-6 }
        assertEquals(0, unseen.size)
        m.advance(at(30))
        val guess = m.tracks[0]
        m.ingest(at(30), listOf(det(guess.xPx + 3, guess.yPx + 3))) // where the model says
        assertEquals(1, m.tracks.size)
        m.advance(at(31)) // the next frame is the first drawn again
        assertTrue(
            m.tracks[0]
                .trail
                .last()
                .gap,
        )
    }
}

class TrackManagerColorTest {
    private fun colored(
        xPx: Double,
        hueDeg: Double,
        saturation: Double = 0.9,
    ) = det(
        xPx,
        300.0,
        color =
            dev.jtrack.core.detect
                .ColorSample(hueDeg, saturation, 0.9, 200),
    )

    /** A track at x = 100 that has learned the given hue. */
    private fun learned(
        hueDeg: Double,
        saturation: Double = 0.9,
    ): Pair<TrackManager, () -> Int> {
        val m = TrackManager(TrackManagerOptions(filter = GravityKalmanOptions(gPxPerS2 = 0.0)))
        for (i in 0 until 8) m.step(at(i), listOf(colored(100.0, hueDeg, saturation)))
        val id = m.tracks[0].id
        return Pair(m) { m.tracks.firstOrNull { it.id == id }?.hits ?: -1 }
    }

    @Test
    fun `takes a detection of the same hue`() {
        val (m, hits) = learned(0.0)
        val before = hits()
        m.step(at(8), listOf(colored(110.0, 10.0)))
        assertEquals(before + 1, hits())
    }

    @Test
    fun `refuses a detection whose hue is far off even when it is the only one in the gate`() {
        val (m, hits) = learned(0.0)
        val before = hits()
        m.step(at(8), listOf(colored(110.0, 120.0)))
        assertEquals(before, hits())
    }

    @Test
    fun `measures hue distance around the wheel`() {
        val (m, hits) = learned(355.0)
        val before = hits()
        m.step(at(8), listOf(colored(110.0, 5.0)))
        assertEquals(before + 1, hits())
    }

    @Test
    fun `ignores hue altogether when colorAssociation is off`() {
        val m =
            TrackManager(
                TrackManagerOptions(filter = GravityKalmanOptions(gPxPerS2 = 0.0), colorAssociation = false),
            )
        for (i in 0 until 8) m.step(at(i), listOf(colored(100.0, 0.0)))
        val id = m.tracks[0].id
        val before = m.tracks.first { it.id == id }.hits
        m.step(at(8), listOf(colored(110.0, 120.0))) // the other color, 10 px away
        assertEquals(before + 1, m.tracks.first { it.id == id }.hits)
        assertEquals(false, trackerOptionsForFrame(1080.0).colorAssociation)
    }

    @Test
    fun `does not judge a white ball by hue`() {
        val (m, hits) = learned(0.0, 0.2)
        val before = hits()
        m.step(at(8), listOf(colored(110.0, 120.0, 0.2)))
        assertEquals(before + 1, hits())
    }

    @Test
    fun `prefers a farther detection of the right color to a nearer one of a half-wrong color`() {
        val (m, _) = learned(0.0)
        // 10 px away but 47 degrees off (costs about half the gate) against 30 px away and exact.
        m.step(at(8), listOf(colored(110.0, 47.0), colored(130.0, 0.0)))
        val t = m.tracks.first { it.status == TrackStatus.ACTIVE }
        assertTrue(t.xPx > 120)
    }
}
