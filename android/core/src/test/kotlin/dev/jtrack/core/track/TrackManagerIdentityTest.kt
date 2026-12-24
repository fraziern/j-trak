package dev.jtrack.core.track

import dev.jtrack.core.detect.Box
import dev.jtrack.core.detect.Detection
import dev.jtrack.core.detect.ballColorNames
import dev.jtrack.core.synth.CascadeOptions
import dev.jtrack.core.synth.ObserveOptions
import dev.jtrack.core.synth.generateCascade
import dev.jtrack.core.synth.observe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

private const val FRAME = 1 / 60.0

class TrackManagerGravityTest {
    /** A 3-ball cascade at the given gravity, seen with 2 px noise and 30% dropped detections. */
    private fun learn(
        trueG: Double,
        startG: Double,
        learnGravity: Boolean,
        seconds: Double = 20.0,
    ): TrackManager {
        val cascade = generateCascade(CascadeOptions(durationSec = seconds, fps = 60.0, gPxPerS2 = trueG))
        val dets = observe(cascade.frames, ObserveOptions(noiseSigmaPx = 2.0, dropProb = 0.3, seed = 7))
        val m =
            TrackManager(
                TrackManagerOptions(filter = GravityKalmanOptions(gPxPerS2 = startG), learnGravity = learnGravity),
            )
        cascade.frames.forEachIndexed { i, frame -> m.step(frame.tSec, dets[i]) }
        return m
    }

    @Test
    fun `recovers gravity within 2 percent from a wrong start`() {
        val m = learn(2400.0, 6000.0, true)
        assertTrue(m.gravityFitCount > 8)
        assertTrue(abs(m.gravityPxPerS2 / 2400 - 1) < 0.02)
    }

    @Test
    fun `recovers a different gravity too`() {
        val m = learn(3000.0, 1500.0, true)
        assertTrue(abs(m.gravityPxPerS2 / 3000 - 1) < 0.02)
    }

    @Test
    fun `keeps what it learned across a reset but not across resetGravity`() {
        val m = learn(2400.0, 6000.0, true)
        val learned = m.gravityPxPerS2
        assertNotEquals(6000.0, learned, 0.0)
        m.reset()
        assertEquals(learned, m.gravityPxPerS2, 0.0)
        m.resetGravity()
        assertEquals(6000.0, m.gravityPxPerS2, 0.0)
        assertEquals(0, m.gravityFitCount)
    }

    @Test
    fun `leaves gravity alone when not asked to learn it`() {
        val m = learn(2400.0, 6000.0, false, 8.0)
        assertEquals(6000.0, m.gravityPxPerS2, 0.0)
        assertEquals(0, m.gravityFitCount)
    }

    @Test
    fun `tracks better with the learned gravity than with a wrong fixed one`() {
        fun err(
            learnGravity: Boolean,
            seed: Int,
        ): Double {
            val cascade = generateCascade(CascadeOptions(durationSec = 20.0, fps = 60.0, gPxPerS2 = 2400.0))
            val dets = observe(cascade.frames, ObserveOptions(noiseSigmaPx = 2.0, dropProb = 0.5, seed = seed))
            val m =
                TrackManager(
                    TrackManagerOptions(filter = GravityKalmanOptions(gPxPerS2 = 6000.0), learnGravity = learnGravity),
                )
            var sum = 0.0
            var n = 0
            cascade.frames.forEachIndexed { i, frame ->
                m.step(frame.tSec, dets[i])
                if (frame.tSec < 8) return@forEachIndexed // after the estimate has settled
                for (ball in frame.balls) {
                    val near =
                        m.tracks
                            .filter { it.status == TrackStatus.ACTIVE }
                            .map { hypot(it.xPx - ball.xPx, it.yPx - ball.yPx) }
                            .minOrNull()
                    if (near != null && near < 30) {
                        sum += near
                        n++
                    }
                }
            }
            return sum / maxOf(1, n)
        }

        // Over three noise draws, so a lucky one does not decide it.
        fun total(learn: Boolean): Double = listOf(3, 4, 5).sumOf { err(learn, it) }
        assertTrue(total(true) < total(false))
    }
}

class TrackManagerParkedTest {
    private val opts = TrackManagerOptions(maxMissedRounds = 3, identityClasses = listOf(0, 1, 2), parkSec = 5.0)

    /** Confirms a track of [classId] (moving up 10 px/frame), then lets it die of misses. Returns the clock. */
    private fun liveAndDie(
        m: TrackManager,
        classId: Int,
        xPx: Int = 100,
    ): Double {
        var t = 0.0
        for (i in 0 until 4) {
            m.step(t, listOf(det(xPx, 400 - 10 * i, classId)))
            t += FRAME
        }
        for (i in 0 until 3) {
            m.step(t, emptyList())
            t += FRAME
        }
        assertEquals(0, m.tracks.size)
        return t
    }

    /** Three rounds of a ball of [classId] somewhere else; returns the confirmed track's ID. */
    private fun returnAs(
        m: TrackManager,
        classId: Int,
        fromSec: Double,
    ): Int? {
        var t = fromSec
        for (i in 0 until 3) {
            m.step(t, listOf(det(800, 300 - 10 * i, classId)))
            t += FRAME
        }
        return m.tracks.firstOrNull { it.status == TrackStatus.ACTIVE }?.id
    }

    @Test
    fun `a returning ball of the same class takes its old ID back and no new ID is used up`() {
        val events = mutableListOf<TrackEvent>()
        val m = TrackManager(opts.copy(onEvent = { events.add(it) }))
        val t = liveAndDie(m, 0)
        val next = m.nextTrackId
        assertEquals(1, returnAs(m, 0, t + 1))
        assertEquals(next, m.nextTrackId)
        assertTrue(events.any { it is TrackEvent.Reclaim })
    }

    @Test
    fun `a ball of another class gets a new ID and leaves the parked one for its own color`() {
        val m = TrackManager(opts)
        val t = liveAndDie(m, 0)
        assertEquals(2, returnAs(m, 1, t + 1))
        assertEquals(1, returnAs(m, 0, t + 2))
    }

    @Test
    fun `a parked ID is only given back for parkSec`() {
        val m = TrackManager(opts)
        val t = liveAndDie(m, 0)
        assertEquals(2, returnAs(m, 0, t + 6))
    }

    @Test
    fun `is off with parkSec 0 with no identity classes and for a class that names no one ball`() {
        val cases =
            listOf(
                Pair(opts.copy(parkSec = 0.0), 0),
                Pair(TrackManagerOptions(maxMissedRounds = 3), 0),
                Pair(opts, 3), // 3 is the model's "unknown": not one ball
            )
        for ((o, classId) in cases) {
            val m = TrackManager(o)
            val t = liveAndDie(m, classId)
            assertEquals(2, returnAs(m, classId, t + 1))
        }
    }

    @Test
    fun `a candidate that never got an ID is not parked`() {
        val m = TrackManager(opts)
        m.step(0.0, listOf(det(100, 100, 0)))
        m.step(FRAME, emptyList()) // the tentative track is dropped
        assertEquals(1, returnAs(m, 0, 1.0)) // first ID ever: nothing was reclaimed or skipped
    }

    @Test
    fun `reset forgets parked IDs`() {
        val m = TrackManager(opts)
        val t = liveAndDie(m, 0)
        m.reset()
        assertEquals(2, returnAs(m, 0, t + 1))
    }

    @Test
    fun `an ID is given back once so a second ball of that class while the first is alive gets a new one`() {
        val m = TrackManager(opts)
        val t = liveAndDie(m, 0)
        assertEquals(1, returnAs(m, 0, t + 1))
        var u = t + 1 + 3 / 60.0
        for (k in 0 until 6) {
            m.step(u, listOf(det(800, 300 - 10 * (k + 3), 0), det(300, 700 - 10 * k, 0)))
            u += FRAME
        }
        assertEquals(listOf(1, 2), m.tracks.map { it.id }.sorted())
    }
}

class TrackManagerClassGateTest {
    private val base = TrackManagerOptions(identityClasses = listOf(0, 1, 2), classGate = true)

    /** A class-0 track moving up 10 px/frame, five rounds old; returns the clock after it. */
    private fun classZeroTrack(
        m: TrackManager,
        classId: Int = 0,
    ): Double {
        var t = 0.0
        for (i in 0 until 5) {
            m.step(t, listOf(det(100, 400 - 10 * i, classId)))
            t += FRAME
        }
        return t
    }

    @Test
    fun `a box of another color is not matched to the track and starts its own`() {
        for ((gate, tracks) in listOf(Pair(true, 2), Pair(false, 1))) {
            val m = TrackManager(base.copy(classGate = gate))
            val t = classZeroTrack(m)
            m.step(t, listOf(det(100, 350, 1)))
            assertEquals(tracks, m.tracks.size)
        }
    }

    @Test
    fun `takes the box of its own color even when one of another color is nearer`() {
        val m = TrackManager(base)
        val t = classZeroTrack(m)
        m.step(t, listOf(det(100, 350, 1), det(135, 350, 0)))
        assertTrue(m.tracks.first { it.id == 1 }.xPx > 120)
    }

    @Test
    fun `does not bar an unknown-class box a faint box or a young track`() {
        val young = TrackManager(base)
        young.step(0.0, listOf(det(100, 400, 0)))
        young.step(FRAME, listOf(det(100, 390, 1))) // one vote is not a color yet: it matches
        assertEquals(1, young.tracks.size)
        for (other in listOf(det(100, 350, 3), det(100, 350, 1, 0.4))) {
            val m = TrackManager(base)
            val t = classZeroTrack(m)
            m.step(t, listOf(other))
            assertEquals(1, m.tracks.size)
        }
    }

    @Test
    fun `one misclassified box does not change the track color`() {
        val m = TrackManager(base.copy(classMismatchCostPx = 30.0))
        var t = classZeroTrack(m)
        m.step(t, listOf(det(100, 350, 1))) // a lone class-1 box keeps the track (soft gate): one vote
        t += FRAME
        m.advance(t)
        // Class 1 is nearer (about 5 px) but costs 30 more; class 0 is about 25 px away. The track is still class 0
        // after one stray vote, so it takes the class-0 box.
        m.ingest(t, listOf(det(100, 345, 1), det(125, 345, 0)))
        assertTrue(m.tracks.first { it.id == 1 }.xPx > 120)
    }

    @Test
    fun `with a finite mismatch cost a lone box of another color still keeps the track`() {
        val m = TrackManager(base.copy(classMismatchCostPx = 30.0))
        val t = classZeroTrack(m)
        m.step(t, listOf(det(100, 350, 1)))
        assertEquals(1, m.tracks.size)
    }

    @Test
    fun `a lost track does not re-attach to a box of another color`() {
        val m = TrackManager(base.copy(maxMissedRounds = 3))
        var t = classZeroTrack(m)
        m.step(t, emptyList()) // lost for a round
        t += FRAME
        m.step(t, listOf(det(100, 330, 1)))
        // The class-1 box starts its own track; the class-0 track is not given it.
        assertTrue(m.tracks.count { it.status != TrackStatus.TENTATIVE } <= 1)
        assertTrue(m.tracks.any { it.status == TrackStatus.TENTATIVE })
    }
}

class TrackManagerParkedPathsTest {
    private val opts = TrackManagerOptions(identityClasses = listOf(0, 1, 2), parkSec = 5.0)

    /** Three rounds of a class-0 ball somewhere else; returns the confirmed track's ID. */
    private fun returnAs(
        m: TrackManager,
        fromSec: Double,
    ): Int? {
        var t = fromSec
        for (i in 0 until 3) {
            m.step(t, listOf(det(800, 150 - 10 * i, 0)))
            t += FRAME
        }
        return m.tracks.firstOrNull { it.status == TrackStatus.ACTIVE }?.id
    }

    @Test
    fun `a track that falls out of the frame is parked`() {
        val m = TrackManager(opts.copy(maxYPx = 300.0, maxCoastSec = 5.0)) // only the fall can end it
        var t = 0.0
        for (i in 0 until 5) {
            m.step(t, listOf(det(100, 100 + 10 * i, 0))) // falling at 600 px/s
            t += FRAME
        }
        for (i in 0 until 40) {
            m.advance(t)
            t += FRAME
        }
        assertEquals(0, m.tracks.size)
        assertEquals(1, returnAs(m, t + 1))
    }

    @Test
    fun `a track that coasts too long without a detection is parked`() {
        val m = TrackManager(opts)
        var t = 0.0
        for (i in 0 until 5) {
            m.step(t, listOf(det(100, 400 - 10 * i, 0)))
            t += FRAME
        }
        for (i in 0 until 40) {
            m.advance(t) // past maxCoastSec (0.5 s)
            t += FRAME
        }
        assertEquals(0, m.tracks.size)
        assertEquals(1, returnAs(m, t + 1))
    }

    @Test
    fun `a held ball that is never seen again is parked when its dormant timeout runs out`() {
        val m = TrackManager(opts)
        var t = 0.0
        for (i in 0 until 20) {
            m.step(t, listOf(det(100, 100, 0))) // at rest: held
            t += FRAME
        }
        m.step(t, emptyList()) // a missed round: dormant, not dead
        assertEquals(TrackStatus.DORMANT, m.tracks[0].status)
        t += 6 // past dormantTimeoutSec (5 s); the next detector round removes it
        m.step(t, emptyList())
        assertEquals(0, m.tracks.size)
        assertEquals(1, returnAs(m, t + 1))
    }

    @Test
    fun `the reclaim event says which ID came back its class and how long it was gone`() {
        val events = mutableListOf<TrackEvent>()
        val m = TrackManager(opts.copy(maxMissedRounds = 3, onEvent = { events.add(it) }))
        var t = 0.0
        for (i in 0 until 4) {
            m.step(t, listOf(det(100, 400 - 10 * i, 0)))
            t += FRAME
        }
        for (i in 0 until 3) {
            m.step(t, emptyList())
            t += FRAME
        }
        returnAs(m, t + 1)
        val reclaim = events.filterIsInstance<TrackEvent.Reclaim>().first()
        assertEquals(1, reclaim.id)
        assertEquals(0, reclaim.classId)
        assertTrue(reclaim.parkedSec > 0.9)
    }

    @Test
    fun `a dropped candidate reports its class speed and last position in the death event`() {
        val events = mutableListOf<TrackEvent>()
        val m = TrackManager(opts.copy(onEvent = { events.add(it) }))
        m.step(0.0, listOf(det(100, 100, 2)))
        m.step(FRAME, emptyList())
        val death = events.filterIsInstance<TrackEvent.Death>().first()
        assertEquals(DeathReason.TENTATIVE, death.reason)
        assertEquals(0, death.id)
        assertEquals(2, death.classId)
        assertEquals(100.0, death.lastXPx, 0.0)
        assertEquals(100.0, death.lastYPx, 0.0)
    }

    @Test
    fun `rejects a negative or NaN parkSec`() {
        assertTrue(rejects { TrackManager(TrackManagerOptions(parkSec = -1.0)) })
        assertTrue(rejects { TrackManager(TrackManagerOptions(parkSec = Double.NaN)) })
    }

    @Test
    fun `the box that confirms a track counts for its class before the ID is chosen`() {
        val m = TrackManager(opts)
        // A parked class-1 ball, then a track of class-0 boxes whose third (confirming) box is class 1.
        var t = 0.0
        for (i in 0 until 4) {
            m.step(t, listOf(det(100, 400 - 10 * i, 1)))
            t += FRAME
        }
        for (i in 0 until 40) {
            m.advance(t) // dies by coasting: class 1 parked
            t += FRAME
        }
        assertEquals(0, m.tracks.size)
        val born = t + 1
        m.step(born, listOf(det(800, 300, 0)))
        m.step(born + 1 / 60.0, listOf(det(800, 290, 0)))
        m.step(born + 2 / 60.0, listOf(det(800, 280, 1)))
        assertEquals(1, m.tracks.firstOrNull { it.status == TrackStatus.ACTIVE }?.id)
    }
}

class TrackColorClassTest {
    @Test
    fun `the color class is that of most recent boxes, not of the last one`() {
        val m = TrackManager(trackerOptionsForFrame(720.0))
        val names = listOf("purple", "purple", "unknown", "purple", "purple", "red")
        names.forEachIndexed { i, name ->
            val x = 300.0 + i * 5
            // An unsure wrong name: the class gate keeps a sure one off this track.
            val score = if (name == "red") 0.4 else 0.9
            m.step(i * FRAME, listOf(Detection(Box(x, 300.0, x + 40, 340.0), score, ballColorNames.indexOf(name))))
        }
        val track = m.tracks.single()
        assertEquals("purple", ballColorNames[checkNotNull(track.colorClassId)])
        assertEquals("the last box's", "red", ballColorNames[track.classId])
    }
}
