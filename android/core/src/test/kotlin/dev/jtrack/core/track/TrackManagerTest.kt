package dev.jtrack.core.track

import dev.jtrack.core.detect.Box
import dev.jtrack.core.detect.ColorSample
import dev.jtrack.core.detect.Detection
import dev.jtrack.core.synth.CascadeOptions
import dev.jtrack.core.synth.ObserveOptions
import dev.jtrack.core.synth.generateCascade
import dev.jtrack.core.synth.observe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot
import kotlin.math.max

private const val RADIUS_PX = 10.0
private const val FRAME = 1 / 60.0

/** Port of the shared helpers at the top of `src/track/trackManager.test.ts`. */
fun det(
    xPx: Double,
    yPx: Double,
    classId: Int = 0,
    score: Double = 0.9,
    color: ColorSample? = null,
): Detection = Detection(Box(xPx - 10, yPx - 10, xPx + 10, yPx + 10), score, classId, color)

fun det(
    xPx: Int,
    yPx: Int,
    classId: Int = 0,
    score: Double = 0.9,
): Detection = det(xPx.toDouble(), yPx.toDouble(), classId, score)

/** The frame time `i / 60`. */
fun at(i: Int): Double = i / 60.0

fun TrackManager.step(
    tSec: Double,
    detections: List<Detection>,
) {
    advance(tSec)
    ingest(tSec, detections)
}

fun rejects(block: () -> Unit): Boolean =
    try {
        block()
        false
    } catch (_: IllegalArgumentException) {
        true
    }

private data class RunResult(
    val ids: Map<Int, Set<Int>>,
    val confirmed: List<Int>,
    val issued: Int,
)

/** Runs a cascade through the manager; returns the track id each ball had on each confirmed frame. */
@Suppress("LongMethod")
private fun run(
    dropProb: Double = 0.3,
    noiseSigmaPx: Double = 2.0,
    everyFrames: Int = 1,
    latencyFrames: Int = 0,
    durationSec: Double = 30.0,
    seed: Int = 4,
): RunResult {
    val cascade = generateCascade(CascadeOptions(durationSec = durationSec, fps = 60.0))
    val dets = observe(cascade.frames, ObserveOptions(noiseSigmaPx, dropProb, everyFrames, seed = seed))
    val mgr = TrackManager()
    val ids = mutableMapOf<Int, MutableSet<Int>>()
    val confirmed = mutableListOf<Int>()
    var issued = 0
    val warmupFrames = 120 // 2 s: births and the first catch happen here
    cascade.frames.forEachIndexed { i, frame ->
        mgr.advance(frame.tSec)
        val arriving = i - latencyFrames
        // A frame without a detection round is not a round: an empty result is only a real miss when the detector
        // ran, which `observe` encodes as an empty array on skipped frames.
        if (arriving >= 0 && arriving % everyFrames == 0) {
            mgr.ingest(cascade.frames[arriving].tSec, dets[arriving])
        }
        if (i < warmupFrames) return@forEachIndexed
        val active = mgr.tracks.filter { it.status != TrackStatus.TENTATIVE }
        confirmed.add(active.size)
        issued = max(issued, mgr.tracks.maxOfOrNull { it.id } ?: 0)
        for (ball in frame.balls) {
            // The track nearest this ball, if it is close enough to be its own.
            var best: Pair<Int, Double>? = null
            for (t in active) {
                val d = hypot(t.xPx - ball.xPx, t.yPx - ball.yPx)
                if (d < 25 && (best == null || d < best.second)) best = Pair(t.id, d)
            }
            if (best == null) continue
            // Balls that touch or cross are ambiguous for a nearest-track check: skip those frames.
            val alone =
                frame.balls.all { o -> o.id == ball.id || hypot(o.xPx - ball.xPx, o.yPx - ball.yPx) > 2 * RADIUS_PX }
            if (!alone) continue
            ids.getOrPut(ball.id) { mutableSetOf() }.add(best.first)
        }
    }
    return RunResult(ids, confirmed, issued)
}

class TrackManagerCascadeTest {
    @Test
    fun `keeps 3 stable IDs with 30 percent dropped detections`() {
        val r = run()
        for (id in 0..2) assertEquals(1, r.ids[id]?.size)
        assertEquals(
            3,
            r.ids.values
                .map { it.first() }
                .toSet()
                .size,
        )
        assertTrue(r.confirmed.all { it == 3 })
    }

    @Test
    fun `does not lose tracks when every detection arrives 3 frames late`() {
        // Identity at the exact crossing of two balls is a coin flip without color, so this checks that no track is
        // lost and re-born (a new ID) instead.
        val r = run(latencyFrames = 3)
        assertTrue(r.issued <= 4)
        assertTrue(r.confirmed.count { it == 3 }.toDouble() / r.confirmed.size > 0.95)
    }

    @Test
    fun `works for several seeds`() {
        for (seed in listOf(1, 2, 3, 5, 8)) {
            val r = run(seed = seed, durationSec = 20.0)
            for (id in 0..2) assertEquals(1, r.ids[id]?.size)
        }
    }
}

class TrackManagerLifecycleTest {
    @Test
    fun `a detection starts a tentative track with no ID and the third match confirms it`() {
        val m = TrackManager()
        for (i in 0 until 3) {
            m.step(at(i), listOf(det(100.0 + i, 100.0)))
            val t = m.tracks.first()
            assertEquals(if (i < 2) TrackStatus.TENTATIVE else TrackStatus.ACTIVE, t.status)
            assertEquals(if (i < 2) 0 else 1, t.id)
        }
    }

    @Test
    fun `a fresh fast throw seen every other frame is confirmed not reborn each round`() {
        val heightPx = 720.0
        val m = TrackManager(trackerOptionsForFrame(heightPx))
        val births = mutableListOf<Double>()
        val m2 =
            TrackManager(
                trackerOptionsForFrame(heightPx).copy(
                    onEvent = { e -> if (e is TrackEvent.Birth) births.add(e.nowSec) },
                ),
            )
        for (mgr in listOf(m, m2)) {
            for (i in 0 until 4) {
                val tSec = (i * 2) / 60.0
                mgr.step(tSec, listOf(det(300.0, 600 - 1900 * tSec + 4900 * tSec * tSec)))
            }
        }
        assertEquals(1, m.tracks.count { it.status == TrackStatus.ACTIVE })
        assertEquals(1, births.size)
    }

    @Test
    fun `a weak detection can continue a track but not start one`() {
        val m = TrackManager()
        m.step(0.0, listOf(det(100.0, 100.0, score = 0.4)))
        assertEquals(0, m.tracks.size)
    }

    @Test
    fun `a second box on a ball that is already matched does not start a track`() {
        val m = TrackManager()
        for (i in 0 until 4) m.step(at(i), listOf(det(100, 100, 0), det(102, 101, 3, 0.8)))
        assertEquals(1, m.tracks.size)
    }

    @Test
    fun `a tentative track that misses a round is dropped`() {
        val m = TrackManager()
        m.step(0.0, listOf(det(100, 100)))
        m.step(FRAME, emptyList())
        assertEquals(0, m.tracks.size)
    }

    @Test
    fun `a fast active track dies after maxMissedRounds misses`() {
        val m = TrackManager(TrackManagerOptions(maxMissedRounds = 3))
        var t = 0.0
        for (i in 0 until 4) {
            m.step(t, listOf(det(100, 400 - 10 * i)))
            t += FRAME
        }
        assertEquals(1, m.tracks.size)
        for (i in 0 until 3) {
            t += FRAME
            m.step(t, emptyList())
            assertEquals(if (i < 2) 1 else 0, m.tracks.size)
        }
    }

    @Test
    fun `a slow track goes dormant holds its place and wakes up on a detection nearby`() {
        val m = TrackManager()
        var t = 0.0
        for (i in 0 until 15) {
            m.step(t, listOf(det(300, 500)))
            t += FRAME
        }
        val id = m.tracks[0].id
        t += FRAME
        m.step(t, emptyList())
        assertEquals(TrackStatus.DORMANT, m.tracks[0].status)
        val before = m.tracks[0]
        for (i in 0 until 60) {
            t += FRAME
            m.advance(t)
        }
        assertEquals(before.xPx, m.tracks[0].xPx, 1e-9)
        assertEquals(before.yPx, m.tracks[0].yPx, 1e-9)
        m.ingest(t, listOf(det(330, 480)))
        assertEquals(1, m.tracks.size)
        assertEquals(id, m.tracks[0].id)
        assertEquals(TrackStatus.ACTIVE, m.tracks[0].status)
    }

    @Test
    fun `a dormant track is removed after the timeout`() {
        val m = TrackManager(TrackManagerOptions(dormantTimeoutSec = 1.0))
        for (i in 0 until 15) m.step(at(i), listOf(det(300, 500)))
        m.step(at(16), emptyList())
        m.ingest(at(2), emptyList())
        assertEquals(TrackStatus.DORMANT, m.tracks[0].status)
        m.step(3.0, emptyList())
        assertEquals(0, m.tracks.size)
    }

    @Test
    fun `two detections far apart make two tracks and ids are not reused after reset`() {
        val m = TrackManager()

        fun confirm() {
            for (i in 0 until 3) m.step(at(i), listOf(det(100, 100), det(500, 100)))
        }
        confirm()
        assertEquals(listOf(1, 2), m.tracks.map { it.id })
        m.reset()
        confirm()
        assertEquals(listOf(3, 4), m.tracks.map { it.id })
    }

    @Test
    fun `keeps about trailSec of trail`() {
        val m = TrackManager(TrackManagerOptions(trailSec = 0.5))
        for (i in 0 until 120) m.step(at(i), listOf(det(100, 100)))
        val trail = m.tracks[0].trail
        assertTrue(trail.size > 25)
        assertTrue(trail.size <= 32)
    }

    @Test
    fun `resets when time goes backwards and rejects bad options`() {
        val m = TrackManager()
        m.step(1.0, listOf(det(100, 100)))
        m.advance(0.5)
        assertEquals(0, m.tracks.size)
        assertTrue(rejects { TrackManager(TrackManagerOptions(gatePx = 0.0)) })
    }
}

class TrackManagerSlowBallTest {
    /** Detections of a ball thrown straight up at t = 0 under the default 2400 px/s^2 gravity. */
    private fun rising(t: Double): Detection = det(300.0, 800 - 1200 * t + 1200 * t * t)

    @Test
    fun `stays in flight through a missed round near its apex`() {
        val m = TrackManager()
        var t = 0.0
        while (t < 0.47) {
            m.step(t, listOf(rising(t)))
            t += FRAME
        }
        assertEquals(listOf(TrackStatus.ACTIVE), m.tracks.map { it.status })
        t += FRAME
        m.step(t, emptyList())
        assertEquals(listOf(TrackStatus.ACTIVE), m.tracks.map { it.status })
    }

    @Test
    fun `a ball that came to rest after falling into a hand goes dormant on a missed round`() {
        val m = TrackManager()
        var t = 0.0
        for (i in 0 until 10) {
            m.step(t, listOf(det(300.0, 400 + 1200 * t))) // falling fast
            t += FRAME
        }
        val landedY = 400 + 1200 * t
        for (i in 0 until 12) {
            m.step(t, listOf(det(300.0, landedY))) // caught: at rest
            t += FRAME
        }
        m.step(t, emptyList())
        assertEquals(listOf(TrackStatus.DORMANT), m.tracks.map { it.status })
    }

    @Test
    fun `a ball at rest in a hand is held a ball at its apex is not at the same gravity`() {
        val rest = TrackManager()
        for (i in 0 until 20) rest.step(at(i), listOf(det(300, 500)))
        rest.step(at(20), emptyList())
        assertEquals(TrackStatus.DORMANT, rest.tracks[0].status)
        val apex = TrackManager()
        var t = 0.0
        while (t < 0.56) {
            apex.step(t, listOf(rising(t))) // through the apex at 0.5 s
            t += FRAME
        }
        assertEquals(TrackStatus.ACTIVE, apex.tracks[0].status)
    }

    @Test
    fun `lastRisingSec is stamped while a ball flies up and stays negative infinity for a carried ball`() {
        val rising = TrackManager()
        var t = 0.0
        while (t < 0.4) {
            rising.step(t, listOf(det(300.0, 800 - 1200 * t + 1200 * t * t)))
            t += FRAME
        }
        val flyer = rising.tracks[0]
        assertTrue(flyer.lastRisingSec > 0.2)
        assertTrue(flyer.lastRisingSec <= t)
        val carried = TrackManager()
        for (i in 0 until 30) carried.step(at(i), listOf(det(300, 500)))
        assertEquals(Double.NEGATIVE_INFINITY, carried.tracks[0].lastRisingSec, 0.0)
    }
}

class TrackManagerExpectedBallsTest {
    private fun weakBox(
        score: Double = 0.6,
        x: Int = 500,
    ) = det(x, 100, score = score)

    /** Two confirmed balls, then one round with a lone weak box far from both. */
    private fun weakBoxAfterTwoBalls(opts: TrackManagerOptions): Int {
        val m = TrackManager(opts)
        for (i in 0 until 4) m.step(at(i), listOf(det(100, 100), det(300, 100)))
        assertEquals(2, m.tracks.count { it.status == TrackStatus.ACTIVE })
        m.step(at(4), listOf(det(100, 100), det(300, 100), weakBox()))
        return m.tracks.size
    }

    @Test
    fun `a box that would start a third track needs a higher score once two balls are known`() {
        assertEquals(3, weakBoxAfterTwoBalls(TrackManagerOptions()))
        assertEquals(2, weakBoxAfterTwoBalls(TrackManagerOptions(expectedBalls = 2, fullBirthBoost = 0.15)))
        assertEquals(3, weakBoxAfterTwoBalls(TrackManagerOptions(expectedBalls = 2, fullBirthBoost = 0.05)))
        assertEquals(3, weakBoxAfterTwoBalls(TrackManagerOptions(expectedBalls = 3, fullBirthBoost = 0.15)))
    }

    @Test
    fun `changes nothing unless a boost is set`() {
        assertEquals(3, weakBoxAfterTwoBalls(TrackManagerOptions(expectedBalls = 2)))
    }

    @Test
    fun `counts a held dormant ball but not a tentative track`() {
        val cap = TrackManagerOptions(expectedBalls = 2, fullBirthBoost = 0.15)
        val held = TrackManager(cap)
        for (i in 0 until 4) held.step(at(i), listOf(det(100, 100), det(300, 100)))
        held.step(at(4), listOf(det(100, 100)))
        assertEquals(
            listOf(TrackStatus.ACTIVE, TrackStatus.DORMANT),
            held.tracks.map { it.status }.sortedBy { it.name },
        )
        held.step(at(5), listOf(det(100, 100), weakBox()))
        assertEquals(2, held.tracks.size)
        val young = TrackManager(cap)
        for (i in 0 until 4) young.step(at(i), listOf(det(100, 100)))
        young.step(at(4), listOf(det(100, 100), det(300, 100))) // B is tentative
        young.step(at(5), listOf(det(100, 100), det(300, 100), weakBox()))
        assertEquals(3, young.tracks.size)
    }

    @Test
    fun `a strong box still starts a track when the count is reached`() {
        val m = TrackManager(TrackManagerOptions(expectedBalls = 2, fullBirthBoost = 0.15))
        for (i in 0 until 4) m.step(at(i), listOf(det(100, 100), det(300, 100)))
        m.step(at(4), listOf(det(100, 100), det(300, 100), det(500, 100)))
        assertEquals(3, m.tracks.size)
    }

    @Test
    fun `can be changed while running and removed`() {
        val m = TrackManager(TrackManagerOptions(expectedBalls = 2, fullBirthBoost = 0.15))
        for (i in 0 until 4) m.step(at(i), listOf(det(100, 100), det(300, 100)))
        m.setExpectedBalls(null)
        m.step(at(4), listOf(det(100, 100), det(300, 100), weakBox()))
        assertEquals(3, m.tracks.size)
    }

    @Test
    fun `rejects a count that is not a positive integer`() {
        assertTrue(rejects { TrackManager(TrackManagerOptions(expectedBalls = 0)) })
        assertTrue(rejects { TrackManager(TrackManagerOptions(fullBirthBoost = -0.1)) })
        assertTrue(rejects { TrackManager().setExpectedBalls(-1) })
    }
}

class TrackManagerCoastingTest {
    @Test
    fun `drops a moving track when no detection round arrives for too long`() {
        val m = TrackManager(TrackManagerOptions(maxCoastSec = 0.5))
        var t = 0.0
        for (i in 0 until 10) {
            m.step(t, listOf(det(300, 800 - 20 * i))) // rising fast
            t += FRAME
        }
        assertEquals(1, m.tracks.size)
        for (i in 0 until 40) {
            m.advance(t) // the detector has gone quiet
            t += FRAME
        }
        assertEquals(0, m.tracks.size)
    }

    @Test
    fun `a held ball goes dormant instead when the detector goes quiet`() {
        val m = TrackManager(TrackManagerOptions(maxCoastSec = 0.5))
        var t = 0.0
        for (i in 0 until 20) {
            m.step(t, listOf(det(300, 500)))
            t += FRAME
        }
        for (i in 0 until 60) {
            m.advance(t)
            t += FRAME
        }
        assertEquals(listOf(TrackStatus.DORMANT), m.tracks.map { it.status })
    }

    @Test
    fun `advances the tracks to a detection stamped later than the last advance`() {
        val m = TrackManager()
        var t = 0.0
        for (i in 0 until 6) {
            m.step(t, listOf(det(100 + 20 * i, 500))) // 1200 px/s to the right
            t += FRAME
        }
        // The detector reports a frame the tracker was never advanced to.
        m.ingest(t + 2 / 60.0, listOf(det(100 + 20 * 8, 500)))
        assertEquals(1, m.tracks.size)
        assertTrue(m.tracks[0].xPx > 240)
        assertNotEquals(TrackStatus.TENTATIVE, m.tracks[0].status)
    }
}

class TrackManagerLateAndOptionsTest {
    private val g = 10800.0

    /** One ball on a parabola, 60 fps; its detection for frame i is reported `lag` frames late. */
    private fun lateRun(lag: Int): List<Double> {
        val m = TrackManager(TrackManagerOptions(filter = GravityKalmanOptions(gPxPerS2 = g)))

        fun truth(i: Int): Pair<Double, Double> {
            val t = i / 60.0
            return Pair(300 + 600 * t, 900 - 2600 * t + 0.5 * g * t * t)
        }
        val errors = mutableListOf<Double>()
        for (i in 0 until 24) {
            m.advance(at(i))
            if (i >= lag) {
                val p = truth(i - lag)
                m.ingest(at(i - lag), listOf(det(p.first, p.second)))
            }
            val t = m.tracks.firstOrNull()
            if (i >= 14 && t != null) {
                val p = truth(i)
                errors.add(hypot(t.xPx - p.first, t.yPx - p.second))
            }
        }
        return errors
    }

    @Test
    fun `a detection that arrives 2 frames late still puts the track on the ball now`() {
        val errors = lateRun(2)
        assertTrue(errors.size > 5)
        assertTrue(errors.max() < 8)
    }

    @Test
    fun `is as good late as on time give or take a little`() {
        assertTrue(lateRun(3).max() < lateRun(0).max() + 8)
    }

    @Test
    fun `puts the color of the matched boxes on the track`() {
        val m = TrackManager()
        val color = ColorSample(200.0, 0.6, 0.9, 80)
        for (i in 0 until 4) m.step(at(i), listOf(det(100.0, 100.0, color = color)))
        val c = m.tracks[0].color!!
        assertEquals(200.0, c.hueDeg, 1e-3)
        assertEquals(320, c.pixels)
    }

    @Test
    fun `a track without colored boxes has no color`() {
        val m = TrackManager()
        for (i in 0 until 4) m.step(at(i), listOf(det(100, 100)))
        assertNull(m.tracks[0].color)
    }

    @Test
    fun `keeps counting IDs from firstId and says which comes next`() {
        val m = TrackManager(TrackManagerOptions(firstId = 7))
        for (i in 0 until 3) m.step(at(i), listOf(det(100, 100)))
        assertEquals(7, m.tracks[0].id)
        assertEquals(8, m.nextTrackId)
    }

    @Test
    fun `trackerOptionsForFrame turns the class gate on and scales pixel options with the frame height`() {
        assertTrue(trackerOptionsForFrame(720.0).classGate)
        val hd = trackerOptionsForFrame(720.0)
        val full = trackerOptionsForFrame(1080.0)
        assertEquals(1.5 * hd.gatePx, full.gatePx, 1e-9)
        assertEquals(1.5 * hd.reachSpeedPxPerS, full.reachSpeedPxPerS, 1e-9)
        assertEquals(1.5 * hd.restartVelocitySigmaPxPerS, full.restartVelocitySigmaPxPerS, 1e-9)
        assertEquals(10800.0, full.filter.gPxPerS2, 0.0)
        assertTrue(rejects { trackerOptionsForFrame(0.0) })
    }
}

class TrackManagerTrailsTest {
    @Test
    fun `a late detection redraws the trail points it changed`() {
        val m = TrackManager(TrackManagerOptions(filter = GravityKalmanOptions(gPxPerS2 = 0.0)))
        for (i in 0 until 12) {
            m.advance(at(i))
            if (i >= 1) m.ingest(at(i - 1), listOf(det(100 + 20 * (i - 1), 500)))
        }
        val before = m.tracks[0].trail.map { it.xPx }
        m.advance(at(12))
        m.ingest(at(11), listOf(det(100 + 20 * 11 + 6, 500))) // 6 px off, within the gate and reset radius
        val after = m.tracks[0].trail.map { it.xPx }
        assertEquals(before.take(5), after.take(5)) // old points are untouched
        assertEquals(before.size + 1, after.size)
        assertNotEquals(before.last(), after[after.size - 2], 0.0) // the changed frame moved
    }

    private fun restTrail(jumpPx: Int): List<TrailPoint> {
        val m = TrackManager(TrackManagerOptions(trailBreakPx = 25.0))
        for (i in 0 until 12) m.step(at(i), listOf(det(100, 500))) // at rest
        for (i in 12 until 16) m.step(at(i), listOf(det(100 + jumpPx * (i - 11), 500))) // the rest model breaks
        return m.tracks[0].trail
    }

    @Test
    fun `starts a new stroke where the filter restarts with a big jump`() {
        val trail = restTrail(40)
        assertTrue(trail.any { it.gap })
        assertFalse(trail[0].gap)
    }

    @Test
    fun `keeps the line continuous when a restart only corrects the ring a little`() {
        assertFalse(restTrail(15).any { it.gap })
    }
}
