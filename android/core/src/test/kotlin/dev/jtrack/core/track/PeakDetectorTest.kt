package dev.jtrack.core.track

import dev.jtrack.core.synth.CascadeOptions
import dev.jtrack.core.synth.ObserveOptions
import dev.jtrack.core.synth.generateCascade
import dev.jtrack.core.synth.observe
import dev.jtrack.core.synth.seededRandom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

private const val G = 2400.0
private const val FPS = 60.0

/** A track view with just what the detector reads. */
private fun track(
    id: Int,
    trail: List<TrailPoint>,
    status: TrackStatus = TrackStatus.ACTIVE,
    sizePx: Double = 0.0,
    // By default always "rising recently": the flights below rise.
    lastRisingSec: Double = Double.POSITIVE_INFINITY,
): Track {
    val last = trail.lastOrNull()
    return Track(
        id = id,
        status = status,
        classId = 1,
        xPx = last?.xPx ?: 0.0,
        yPx = last?.yPx ?: 0.0,
        vxPxPerS = 0.0,
        vyPxPerS = 0.0,
        color = null,
        sinceRestart = 10,
        hits = 10,
        missedRounds = 0,
        coastSec = 0.0,
        lastRisingSec = lastRisingSec,
        trail = trail,
        sizePx = sizePx,
    )
}

private data class Flight(
    val vxPxPerS: Double = 350.0,
    val apexAtSec: Double = 0.42,
    val x0: Double = 500.0,
    val y0: Double = 600.0,
)

/** One throw from (x0, y0): leaves at t = 0 with vy0 < 0, apex at t = -vy0 / g. */
private fun flight(
    tSec: Double,
    f: Flight = Flight(),
): Pair<Double, Double> {
    val vy0 = -G * f.apexAtSec
    return Pair(f.x0 + f.vxPxPerS * tSec, f.y0 + vy0 * tSec + 0.5 * G * tSec * tSec)
}

private fun pt(
    t: Double,
    p: Pair<Double, Double>,
    gap: Boolean = false,
) = TrailPoint(t, p.first, p.second, gap)

/** Feeds a trail of a flight frame by frame (as the tracker's 1 s trail would grow); returns the peaks. */
private fun runFlight(
    noiseSigmaPx: Double,
    seed: Int,
    f: Flight = Flight(),
    durationSec: Double = 1.0,
    detector: PeakDetector = PeakDetector(),
): List<Peak> {
    val rand = seededRandom(seed)

    fun gauss(): Double = sqrt(-2 * ln(rand() + 1e-12)) * cos(2 * PI * rand())
    val trail = mutableListOf<TrailPoint>()
    val peaks = mutableListOf<Peak>()
    val frames = Math.round(durationSec * FPS).toInt()
    for (i in 0 until frames) {
        val t = i / FPS
        val p = flight(t, f)
        trail.add(TrailPoint(t, p.first + noiseSigmaPx * gauss(), p.second + noiseSigmaPx * gauss(), i == 0))
        peaks.addAll(detector.update(t, listOf(track(1, trail.toList())), G))
    }
    return peaks
}

class FitApexTest {
    @Test
    fun `finds the exact apex of a noiseless parabola`() {
        val f = Flight(apexAtSec = 0.4, vxPxPerS = -200.0)
        val points = List(12) { i -> pt(i / FPS, flight(i / FPS, f)) }
        val fit = fitApex(points, G)!!
        assertEquals(0.4, fit.tSec, 1e-9)
        val apex = flight(0.4, f)
        assertEquals(apex.second, fit.yPx, 1e-6)
        assertEquals(apex.first, fit.xPx, 1e-6)
        assertTrue(fit.rmsPx < 1e-6)
    }

    @Test
    fun `finds an apex that lies after the last sample and one before the first`() {
        val rising = List(8) { i -> pt(i / FPS, flight(i / FPS)) }
        assertEquals(0.42, fitApex(rising, G)!!.tSec, 1e-9)
        val falling = List(8) { i -> pt(0.6 + i / FPS, flight(0.6 + i / FPS)) }
        assertEquals(0.42, fitApex(falling, G)!!.tSec, 1e-9)
    }

    @Test
    fun `refuses too few points no time span and non-positive gravity`() {
        val p = TrailPoint(0.0, 0.0, 0.0)
        assertNull(fitApex(listOf(p, p, p), G))
        assertNull(fitApex(List(8) { p }, G))
        val pts = List(8) { i -> TrailPoint(i / FPS, 0.0, i.toDouble()) }
        assertNull(fitApex(pts, 0.0))
        assertNull(fitApex(pts, -5.0))
    }
}

class PeakDetectorFlightTest {
    @Test
    fun `reports one peak with the exact apex within a frame of it with no noise`() {
        val peaks = runFlight(0.0, 1)
        assertEquals(1, peaks.size)
        val apex = flight(0.42)
        val peak = peaks[0]
        assertEquals(0.42, peak.tSec, 1e-6)
        assertTrue(hypot(peak.xPx - apex.first, peak.yPx - apex.second) < 0.5)
        assertEquals(1, peak.trackId)
        assertEquals(1, peak.classId)
        // Detected at the first frame at or after the apex, so the feedback latency is about a frame.
        assertTrue(peak.detectedSec - peak.tSec < 1.5 / FPS)
        assertTrue(peak.detectedSec - peak.tSec >= 0)
    }

    @Test
    fun `reports the apex of a ball first seen only 0_1 s before it`() {
        // A track confirmed late in the throw: its trail starts at t = 0.33 s, the apex is at 0.42 s.
        val detector = PeakDetector(peakOptionsForFrame(720.0))
        val trail = mutableListOf<TrailPoint>()
        val peaks = mutableListOf<Peak>()
        for (i in 20 until 40) {
            val t = i / FPS
            trail.add(pt(t, flight(t), i == 20))
            peaks.addAll(detector.update(t, listOf(track(1, trail.toList())), G))
        }
        assertEquals(1, peaks.size)
        assertEquals(0.42, peaks[0].tSec, 0.05)
    }

    @Test
    fun `is within a ball radius with 2 px of noise and never reports twice`() {
        for (seed in 1..10) {
            val peaks = runFlight(2.0, seed)
            assertEquals(1, peaks.size)
            val apex = flight(0.42)
            assertTrue(hypot(peaks[0].xPx - apex.first, peaks[0].yPx - apex.second) < 10)
        }
    }

    @Test
    fun `handles a short throw and a leftward one`() {
        for (f in listOf(Flight(apexAtSec = 0.25), Flight(vxPxPerS = -400.0))) {
            val peaks = runFlight(0.0, 1, f)
            assertEquals(1, peaks.size)
            assertEquals(f.apexAtSec, peaks[0].tSec, 1e-6)
        }
    }

    @Test
    fun `does not report a ball that is only falling`() {
        val detector = PeakDetector()
        val trail = mutableListOf<TrailPoint>()
        val peaks = mutableListOf<Peak>()
        for (i in 0 until 40) {
            val t = 0.6 + i / FPS // already past the apex when the track starts
            trail.add(pt(t, flight(t), i == 0))
            peaks.addAll(detector.update(t, listOf(track(1, trail.toList())), G))
        }
        assertEquals(0, peaks.size)
    }

    @Test
    fun `does not report a ball at rest a dormant or unconfirmed track or a bad fit`() {
        val still = List(40) { i -> TrailPoint(i / FPS, 300.0, 500.0) }
        val detector = PeakDetector()
        val flightTrail = List(40) { i -> pt(i / FPS, flight(i / FPS)) }
        for (i in 8 until 40) {
            val t = i / FPS
            assertTrue(detector.update(t, listOf(track(1, still.take(i + 1))), G).isEmpty())
            val dormant = track(2, flightTrail.take(i + 1), TrackStatus.DORMANT)
            assertTrue(detector.update(t, listOf(dormant), G).isEmpty())
            val tentative = track(2, flightTrail.take(i + 1), TrackStatus.TENTATIVE)
            assertTrue(detector.update(t, listOf(tentative), G).isEmpty())
            assertTrue(detector.update(t, listOf(track(0, flightTrail.take(i + 1))), G).isEmpty())
        }
    }

    @Test
    fun `a restart gap limits the fit to the points after it`() {
        val detector = PeakDetector()
        val peaks = mutableListOf<Peak>()
        val trail = mutableListOf<TrailPoint>()
        for (i in 0 until 40) {
            val t = i / FPS
            trail.add(pt(t, flight(t), i == 0 || i == 15))
            peaks.addAll(detector.update(t, listOf(track(1, trail.toList())), G))
        }
        assertEquals(1, peaks.size)
        assertEquals(0.42, peaks[0].tSec, 1e-6)
        assertTrue(peaks[0].samples <= 12)
        // Without the gap the longest window is used.
        assertTrue(runFlight(0.0, 1)[0].samples > 12)
    }

    @Test
    fun `reports an apex whose clean fit only exists after it`() {
        val detector = PeakDetector()
        val peaks = mutableListOf<Peak>()
        val trail = mutableListOf<TrailPoint>()
        for (i in 0 until 50) {
            val t = i / FPS
            trail.add(pt(t, flight(t), i == 0 || (i in 10..22 && i % 4 == 2)))
            peaks.addAll(detector.update(t, listOf(track(1, trail.toList())), G))
        }
        assertEquals(1, peaks.size)
        assertEquals(0.42, peaks[0].tSec, 1e-6)
    }

    @Test
    fun `does not report a late fit that is noisier than half the residual limit`() {
        val detector = PeakDetector()
        val peaks = mutableListOf<Peak>()
        val trail = mutableListOf<TrailPoint>()
        for (i in 0 until 50) {
            val t = i / FPS
            val p = flight(t)
            val jitter = if (i >= 10) (if (i % 2 == 0) 3.0 else -3.0) else 0.0
            trail.add(TrailPoint(t, p.first, p.second + jitter, i == 0 || (i in 10..22 && i % 4 == 2)))
            peaks.addAll(detector.update(t, listOf(track(1, trail.toList())), G))
        }
        assertTrue(peaks.isEmpty())
    }

    @Test
    fun `does not report an apex from a fall alone`() {
        val detector = PeakDetector()
        val peaks = mutableListOf<Peak>()
        val trail = mutableListOf<TrailPoint>()
        for (i in 0 until 50) {
            val t = i / FPS
            trail.add(pt(t, flight(t), i == 0 || (i in 10..30 && i % 4 == 2)))
            peaks.addAll(detector.update(t, listOf(track(1, trail.toList())), G))
        }
        assertTrue(peaks.isEmpty())
    }

    @Test
    fun `reports a second peak for a second throw of the same track`() {
        val detector = PeakDetector()
        val peaks = mutableListOf<Peak>()
        for (throwNo in 0 until 3) {
            val trail = mutableListOf<TrailPoint>()
            for (i in 0 until 50) {
                val t = throwNo * 1.0 + i / FPS
                trail.add(pt(t, flight(i / FPS), i == 0))
                peaks.addAll(detector.update(t, listOf(track(1, trail.toList())), G))
            }
        }
        assertEquals(3, peaks.size)
        assertEquals(listOf(0.42, 1.42, 2.42), peaks.map { it.tSec }.map { Math.round(it * 1e5) / 1e5 })
    }

    /** The rising half of a flight up to frame 28, with a hook at frame 24. */
    private fun risingThenApex(
        detector: PeakDetector,
        midway: (PeakDetector) -> Unit,
    ): List<Peak> {
        val peaks = mutableListOf<Peak>()
        val trail = mutableListOf<TrailPoint>()
        for (i in 0..28) {
            val t = i / FPS
            trail.add(pt(t, flight(t), i == 0))
            if (i == 24) midway(detector) // armed by now (the apex is at frame 25.2)
            peaks.addAll(detector.update(t, listOf(track(1, trail.toList())), G))
        }
        return peaks
    }

    @Test
    fun `reset forgets that a track was rising so its apex is then not reported`() {
        assertEquals(1, risingThenApex(PeakDetector()) { }.size)
        assertEquals(0, risingThenApex(PeakDetector()) { it.reset() }.size)
    }

    @Test
    fun `time going backwards resets it`() {
        val peaks =
            risingThenApex(PeakDetector()) { d ->
                // The clock jumps back while the track is still there (no fit yet, so its state would stay).
                d.update(0.0, listOf(track(1, listOf(TrailPoint(0.0, 0.0, 0.0)))), G)
            }
        assertEquals(0, peaks.size)
    }

    @Test
    fun `the same frame time twice reports a peak once`() {
        val detector = PeakDetector()
        val trail = mutableListOf<TrailPoint>()
        val peaks = mutableListOf<Peak>()
        for (i in 0..30) {
            val t = i / FPS
            trail.add(pt(t, flight(t), i == 0))
            peaks.addAll(detector.update(t, listOf(track(1, trail.toList())), G))
            peaks.addAll(detector.update(t, listOf(track(1, trail.toList())), G))
        }
        assertEquals(1, peaks.size)
    }

    @Test
    fun `a coasting track whose trail has stopped is not fitted`() {
        val detector = PeakDetector()
        val trail = mutableListOf<TrailPoint>()
        val peaks = mutableListOf<Peak>()
        for (i in 0..20) {
            trail.add(pt(i / FPS, flight(i / FPS), i == 0))
            peaks.addAll(detector.update(i / FPS, listOf(track(1, trail.toList())), G))
        }
        for (i in 21..40) peaks.addAll(detector.update(i / FPS, listOf(track(1, trail.toList())), G))
        assertEquals(0, peaks.size)
    }

    @Test
    fun `drops an apex that is too old by the time it would be reported`() {
        fun report(opts: PeakDetectorOptions): Int {
            val detector = PeakDetector(opts)
            val trail = mutableListOf<TrailPoint>()
            var count = 0
            for (i in 0..43) {
                val t = i / FPS
                trail.add(pt(t, flight(t), i == 0))
                if (i <= 20 || i == 43) count += detector.update(t, listOf(track(1, trail.toList())), G).size
            }
            return count // frames 21-42 were never seen: the first look past the apex is 0.3 s late
        }
        assertEquals(0, report(PeakDetectorOptions()))
        assertEquals(1, report(PeakDetectorOptions(maxStaleSec = 1.0)))
    }

    @Test
    fun `a track reports at most one peak per minPeakGapSec`() {
        fun run(opts: PeakDetectorOptions): Int {
            val detector = PeakDetector(opts)
            val peaks = mutableListOf<Peak>()
            val trail = mutableListOf<TrailPoint>()
            // First throw: apex at 0.42 s. Second throw leaves at 0.6 s with its apex 0.2 s later (0.8 s): two
            // apexes 0.38 s apart on one track.
            for (i in 0 until 60) {
                val t = i / FPS
                val second = t >= 0.6
                val p = if (second) flight(t - 0.6, Flight(apexAtSec = 0.2, y0 = 600.0)) else flight(t)
                trail.add(pt(t, p, i == 0 || Math.abs(t - 0.6) < 1e-9))
                peaks.addAll(detector.update(t, listOf(track(1, trail.toList())), G))
            }
            return peaks.size
        }
        assertEquals(2, run(PeakDetectorOptions()))
        assertEquals(1, run(PeakDetectorOptions(minPeakGapSec = 0.5)))
    }

    @Test
    fun `accepts a noisier trail for a bigger ball because the residual limit scales with its size`() {
        fun report(
            sizePx: Double,
            opts: PeakDetectorOptions = PeakDetectorOptions(),
        ): Int {
            var total = 0
            for (seed in 1..5) {
                val rand = seededRandom(seed)

                fun gauss(): Double = sqrt(-2 * ln(rand() + 1e-12)) * cos(2 * PI * rand())
                val detector = PeakDetector(opts)
                val trail = mutableListOf<TrailPoint>()
                for (i in 0 until 40) {
                    val t = i / FPS
                    val p = flight(t)
                    trail.add(TrailPoint(t, p.first + 6 * gauss(), p.second + 6 * gauss(), i == 0))
                    total += detector.update(t, listOf(track(1, trail.toList(), TrackStatus.ACTIVE, sizePx)), G).size
                }
            }
            return total
        }
        assertTrue(report(0.0) < 2) // a ball of unknown size: the floor only, so noise is refused
        assertTrue(report(90.0) >= 4) // a big ball: most of the five flights are found
        assertEquals(report(0.0), report(90.0, PeakDetectorOptions(maxRmsBallFrac = 0.0)))
        assertEquals(report(0.0), report(Double.NaN)) // an unusable size falls back to the floor
    }

    @Test
    fun `does not report a parabola of a ball that was not flying up lately`() {
        val detector = PeakDetector()
        val peaks = mutableListOf<Peak>()
        val trail = mutableListOf<TrailPoint>()
        for (i in 0 until 50) {
            val t = i / FPS
            trail.add(pt(t, flight(t), i == 0))
            peaks.addAll(detector.update(t, listOf(track(1, trail.toList(), TrackStatus.ACTIVE, 0.0, t - 1)), G))
        }
        assertEquals(0, peaks.size)
    }

    @Test
    fun `measures how long ago the ball rose at the apex not at the report`() {
        fun run(risingBeforeApexSec: Double): Int {
            val detector = PeakDetector()
            val trail = mutableListOf<TrailPoint>()
            var n = 0
            for (i in 0 until 50) {
                val t = i / FPS
                trail.add(pt(t, flight(t), i == 0))
                val tr = track(1, trail.toList(), TrackStatus.ACTIVE, 0.0, 0.42 - risingBeforeApexSec)
                n += detector.update(t, listOf(tr), G).size
            }
            return n
        }
        assertEquals(1, run(0.44)) // inside maxSinceRisingSec (0.45 s) at the apex
        assertEquals(0, run(0.5)) // beyond it
    }

    @Test
    fun `a refused peak does not block the next real one`() {
        val detector = PeakDetector()
        val peaks = mutableListOf<Peak>()
        val trail = mutableListOf<TrailPoint>()
        for (i in 0 until 100) {
            val t = i / FPS
            val second = i >= 50
            val p = if (second) flight(t - 50 / FPS) else flight(t)
            trail.add(pt(t, p, i == 0 || i == 50))
            val tr = track(1, trail.toList(), TrackStatus.ACTIVE, 0.0, if (second) t else t - 1)
            peaks.addAll(detector.update(t, listOf(tr), G))
        }
        assertEquals(1, peaks.size)
        assertEquals(50 / FPS + 0.42, peaks[0].tSec, 1e-3)
    }

    @Test
    fun `validates its options`() {
        assertTrue(rejects { PeakDetector(PeakDetectorOptions(maxRmsBallFrac = -0.1)) })
        assertTrue(rejects { PeakDetector(PeakDetectorOptions(maxRmsBallFrac = Double.NaN)) })
        PeakDetector(PeakDetectorOptions(maxRmsBallFrac = 0.0)) // scaling off
        assertTrue(rejects { PeakDetector(PeakDetectorOptions(windowsSec = emptyList())) })
        assertTrue(rejects { PeakDetector(PeakDetectorOptions(windowsSec = listOf(0.3, -1.0))) })
        assertTrue(rejects { PeakDetector(PeakDetectorOptions(maxRmsPx = 0.0)) })
        assertTrue(rejects { PeakDetector(PeakDetectorOptions(maxTrailAgeSec = 0.0)) })
        assertTrue(rejects { PeakDetector(PeakDetectorOptions(minPeakGapSec = -1.0)) })
        assertTrue(rejects { PeakDetector(PeakDetectorOptions(maxSinceRisingSec = 0.0)) })
        assertTrue(rejects { PeakDetector().update(Double.NaN, emptyList(), G) })
        assertEquals(6.0, peakOptionsForFrame(1080.0).maxRmsPx, 1e-9)
        assertTrue(rejects { peakOptionsForFrame(0.0) })
    }
}

class PeakDetectorCascadeTest {
    private class Found(
        val found: List<Peak>,
        val exact: List<dev.jtrack.core.synth.Peak>,
    )

    /** Runs a cascade through TrackManager + PeakDetector; returns the detected and the exact peaks. */
    private fun run(
        noiseSigmaPx: Double,
        dropProb: Double,
        seed: Int,
        durationSec: Double = 30.0,
    ): Found {
        val cascade = generateCascade(CascadeOptions(durationSec = durationSec, fps = FPS))
        val observeOptions = ObserveOptions(noiseSigmaPx = noiseSigmaPx, dropProb = dropProb, seed = seed)
        val dets = observe(cascade.frames, observeOptions)
        val mgr = TrackManager()
        val detector = PeakDetector()
        val found = mutableListOf<Peak>()
        cascade.frames.forEachIndexed { i, frame ->
            mgr.advance(frame.tSec)
            mgr.ingest(frame.tSec, dets[i])
            found.addAll(detector.update(frame.tSec, mgr.tracks, mgr.gravityPxPerS2))
        }
        // Skip the first seconds (births, gravity settling) and the last (no time to detect).
        return Found(found, cascade.peaks.filter { it.tSec > 2 && it.tSec < durationSec - 1 })
    }

    /** Detected peaks within [windowSec] of an exact one, nearest first. */
    private fun nearby(
        found: List<Peak>,
        exactSec: Double,
        windowSec: Double = 0.15,
    ): List<Peak> =
        found
            .filter { Math.abs(it.tSec - exactSec) <= windowSec }
            .sortedBy { Math.abs(it.tSec - exactSec) }

    @Test
    fun `noiseless every throw has one peak within 0_5 px and no double peaks`() {
        val r = run(0.0, 0.0, 1)
        assertTrue(r.exact.size > 60)
        var worstPx = 0.0
        var missing = 0
        for (e in r.exact) {
            val near = nearby(r.found, e.tSec)
            assertTrue(near.size <= 1)
            val p = near.firstOrNull()
            if (p == null) {
                missing++
                continue
            }
            worstPx = max(worstPx, hypot(p.xPx - e.xPx, p.yPx - e.yPx))
        }
        assertTrue(missing.toDouble() / r.exact.size < 0.05)
        assertTrue(worstPx < 0.5)
    }

    @Test
    fun `noisy with 30 percent dropped detections stays within a ball radius with no double peaks`() {
        for (seed in 1..4) {
            val r = run(2.0, 0.3, seed)
            var missing = 0
            val errors = mutableListOf<Double>()
            for (e in r.exact) {
                val near = nearby(r.found, e.tSec)
                assertTrue(near.size <= 1)
                val p = near.firstOrNull()
                if (p == null) missing++ else errors.add(hypot(p.xPx - e.xPx, p.yPx - e.yPx))
            }
            assertTrue(missing.toDouble() / r.exact.size < 0.1)
            assertTrue(errors.max() < 10)
            // Nothing reported that is not near a real apex.
            val stray =
                r.found.filter { p ->
                    p.tSec > 2 && p.tSec < 29 && r.exact.none { Math.abs(p.tSec - it.tSec) <= 0.15 }
                }
            assertTrue(stray.size <= 2)
        }
    }

    @Test
    fun `reports each peak about a frame after the apex so feedback can stay under 100 ms`() {
        val r = run(2.0, 0.3, 2)
        val lags =
            r.exact
                .mapNotNull { nearby(r.found, it.tSec).firstOrNull() }
                .map { it.detectedSec - it.tSec }
                .sorted()
        assertNotNull(lags.firstOrNull())
        val p95 = lags[Math.floor(0.95 * (lags.size - 1)).toInt()]
        assertTrue(p95 < 0.1)
    }
}

class PeakRejectionTest {
    private fun run(
        from: Int,
        to: Int,
        lastRisingSec: Double = Double.POSITIVE_INFINITY,
        absentFrom: Int = Int.MAX_VALUE,
        frozenFrom: Int = Int.MAX_VALUE,
    ): Pair<List<Peak>, List<PeakRejection>> {
        val rejections = mutableListOf<PeakRejection>()
        val detector = PeakDetector(onRejected = { rejections.add(it) })
        val trail = mutableListOf<TrailPoint>()
        val peaks = mutableListOf<Peak>()
        for (i in from until to) {
            val t = i / FPS
            if (i < frozenFrom) trail.add(pt(t, flight(t), i == from))
            val tracks = if (i >= absentFrom) emptyList() else listOf(track(1, trail.toList(), lastRisingSec = lastRisingSec))
            peaks.addAll(detector.update(t, tracks, G))
        }
        return Pair(peaks, rejections)
    }

    @Test
    fun `a clean throw has no rejection`() {
        val (peaks, rejections) = run(0, 60)
        assertEquals(1, peaks.size)
        assertTrue(rejections.isEmpty())
    }

    @Test
    fun `a ball first seen falling is rejected once as never seen rising`() {
        val (peaks, rejections) = run(36, 76) // starts at 0.6 s, past the 0.42 s apex
        assertTrue(peaks.isEmpty())
        assertEquals(1, rejections.size)
        assertEquals(PeakRejectReason.NEVER_SEEN_RISING, rejections[0].reason)
        assertEquals(0.42, rejections[0].apexSec!!, 0.01)
    }

    @Test
    fun `an apex of a ball not flying up lately is rejected once as not flying`() {
        val (peaks, rejections) = run(0, 60, lastRisingSec = -10.0)
        assertTrue(peaks.isEmpty())
        assertEquals(listOf(PeakRejectReason.NOT_FLYING), rejections.map { it.reason })
        assertTrue(rejections[0].ageSec!! > 10)
    }

    @Test
    fun `a track that ends while rising is rejected as track ended`() {
        val (peaks, rejections) = run(0, 40, absentFrom = 18) // gone at 0.3 s, apex 0.42 s
        assertTrue(peaks.isEmpty())
        assertEquals(listOf(PeakRejectReason.TRACK_ENDED), rejections.map { it.reason })
        assertEquals(1, rejections[0].trackId)
    }

    @Test
    fun `a rising track whose trail goes stale is rejected as fits lost`() {
        val (_, rejections) = run(0, 40, frozenFrom = 18) // no new points from 0.3 s on
        val lost = rejections.filter { it.reason == PeakRejectReason.FITS_LOST }
        assertEquals(1, lost.size)
        assertEquals(true, lost[0].stale)
    }

    @Test
    fun `a rising track whose fit is too noisy is rejected once as no clean fit with its residual`() {
        val rejections = mutableListOf<PeakRejection>()
        val detector = PeakDetector(onRejected = { rejections.add(it) })
        val rand = seededRandom(3)
        val trail = mutableListOf<TrailPoint>()
        for (i in 0 until 40) {
            val t = i / FPS
            val p = flight(t)
            trail.add(TrailPoint(t, p.first + 30 * (rand() - 0.5), p.second + 30 * (rand() - 0.5), i == 0))
            detector.update(t, listOf(track(1, trail.toList())), G)
        }
        val noFit = rejections.filter { it.reason == PeakRejectReason.NO_CLEAN_FIT }
        assertEquals(1, noFit.size)
        assertTrue(noFit[0].rmsPx!! > noFit[0].limitPx!!)
        assertTrue(noFit[0].pointsSinceGap!! >= 6)
    }

    @Test
    fun `a rising track whose trail keeps restarting is rejected as no clean fit with few points`() {
        val rejections = mutableListOf<PeakRejection>()
        val detector = PeakDetector(onRejected = { rejections.add(it) })
        val trail = mutableListOf<TrailPoint>()
        for (i in 0 until 40) {
            val t = i / FPS
            trail.add(pt(t, flight(t), gap = i % 3 == 0)) // a gap every third frame
            detector.update(t, listOf(track(1, trail.toList())), G)
        }
        val noFit = rejections.filter { it.reason == PeakRejectReason.NO_CLEAN_FIT }
        assertEquals(1, noFit.size)
        assertEquals(null, noFit[0].rmsPx)
        assertTrue(noFit[0].pointsSinceGap!! <= 3)
    }
}
