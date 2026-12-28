package dev.jtrack.core.track

import dev.jtrack.core.detect.ColorSample
import dev.jtrack.core.detect.Detection
import dev.jtrack.core.util.jsHypot
import dev.jtrack.core.util.requireNumbers
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Detector-only track manager. Port of `src/track/trackManager.ts` (read its header for the lifecycle): pure, no clock;
 * time is the frame's `mediaTime` in seconds. Two calls drive it, in time order: [advance] moves every track to the
 * frame at `tSec`; [ingest] is one detector round for the frame at `detTSec`, which may be a few frames older than the
 * manager's current time.
 *
 * The operations, their order and the comparisons are the web app's, so a replay agrees with it.
 */
class TrackManager(
    private val opts: TrackManagerOptions = TrackManagerOptions(),
) {
    private val opt = Settings.resolve(opts)
    private val onEvent = opts.onEvent
    private val identityClasses: Set<Int> = opts.identityClasses.toSet()
    private val startGPxPerS2 = opts.filter.gPxPerS2
    private var gPxPerS2 = startGPxPerS2
    private val gravityEstimator: GravityEstimator? =
        if (opts.learnGravity) GravityEstimator(startGPxPerS2, opts.gravityEstimate) else null
    private var expectedBalls: Int? = null
    private var nextId = opts.firstId

    /** Dead confirmed tracks whose ID a returning ball of the same class may take back. */
    private val parked = mutableListOf<Parked>()
    private val tracksList = mutableListOf<InternalTrack>()
    private var nowSec = Double.NEGATIVE_INFINITY

    /** Android only: each ball color's recent boxes, for the rise seed. */
    private val seedBoxes = mutableMapOf<Int, ArrayDeque<SeedBox>>()

    init {
        setExpectedBalls(opts.expectedBalls)
    }

    /** The gravity the filters use now: the estimate from flights once there is one. */
    val gravityPxPerS2: Double get() = gPxPerS2

    /** How many flight fits the gravity estimate rests on; 0 when it is not learned. */
    val gravityFitCount: Int get() = gravityEstimator?.fitCount ?: 0

    /** How many flight fits the gravity was learned from so far. The estimate rests on the newest of them. */
    val gravityFitsTotal: Int get() = gravityEstimator?.totalFits ?: 0

    /** Forget the learned gravity (a new source: the camera and the distance are different). */
    fun resetGravity() {
        gravityEstimator?.reset()
        setGravity(startGPxPerS2)
        for (t in tracksList) t.flight.clear()
    }

    /** The ID the next confirmed track gets. */
    val nextTrackId: Int get() = nextId

    /** All tracks (tentative, active, dormant) by id. Builds new views: call once per frame. */
    val tracks: List<Track> get() = tracksList.map { toView(it, nowSec) }.sortedBy { it.id }

    /** Forget every track (a seek, a source switch). IDs keep counting up. */
    fun reset() {
        tracksList.clear()
        parked.clear()
        seedBoxes.clear()
        nowSec = Double.NEGATIVE_INFINITY
    }

    /** Move the active and tentative tracks to the frame at [tSec] and extend their trails. */
    fun advance(tSec: Double) {
        require(tSec.isFinite()) { "tSec must be finite" }
        if (tSec < nowSec) reset() // time jumped back (a seek the caller missed): start over
        nowSec = tSec
        for (t in tracksList) {
            if (t.life != Life.DORMANT) advanceTrack(t, tSec)
            // Unseen for a while: the model is guessing. Don't draw the guess; the next measured point starts a
            // new piece of the line.
            if (tSec - lastSeenSec(t) > opt.coastTrailSec && !t.held) {
                t.trailGap = true
                continue
            }
            val s = t.kf.state
            t.trail.addLast(TrailPoint(tSec, s.xPx, s.yPx, t.trailGap))
            t.trailGap = false
            while (t.trail.size > 1 && tSec - t.trail.first().tSec > opt.trailSec) t.trail.removeFirst()
        }
        tracksList.removeAll { it.life == Life.DEAD }
    }

    private fun advanceTrack(
        t: InternalTrack,
        tSec: Double,
    ) {
        t.kf.predict(tSec - t.tSec, !t.held)
        t.tSec = tSec
        t.history.addLast(HistoryEntry(tSec, t.kf.snapshot()))
        while (t.history.size > 1 && tSec - t.history.first().tSec > HISTORY_SEC) t.history.removeFirst()
        // Faster than any ball can fly: the filter was fed two different balls, or a bad blob. The position is
        // probably still about right, the velocity is not: forget the velocity.
        val v = t.kf.state
        if (speedOf(v) > opt.maxFlightSpeedPxPerS) {
            t.flight.clear()
            t.kf.init(v.xPx, v.yPx)
            t.history.clear()
            t.history.addLast(HistoryEntry(tSec, t.kf.snapshot()))
            t.sinceRestart = 0
        }
        if (v.vyPxPerS < -2 * opt.heldSpeedPxPerS) t.lastRisingSec = tSec
        if (!t.held && v.yPx > opt.maxYPx && v.vyPxPerS > 0) kill(t, DeathReason.FELL, v)
        // No detection for too long (the detector stalled or lost the ball): a model that keeps falling under
        // gravity is no longer a guess worth showing.
        if (t.life != Life.DEAD && tSec - lastSeenSec(t) > opt.maxCoastSec) {
            if (t.held) rest(t) else kill(t, DeathReason.COAST, v)
        }
    }

    /**
     * Where each track wants a look at the current frame: the tracks that are flying and know their color. Search the
     * pixels there, then report with [applyBlob].
     */
    fun roiRequests(): List<RoiRegion> {
        val requests = mutableListOf<RoiRegion>()
        for (t in tracksList) {
            val color = knownColor(t)
            if (t.life != Life.ACTIVE || t.held || color == null) continue
            val sigma = t.kf.positionSigmaPx
            val marginPx = max(0.5 * t.sizePx, 4 * max(sigma.first, sigma.second))
            val s = t.kf.state
            requests.add(
                RoiRegion(
                    id = t.id,
                    xPx = s.xPx,
                    yPx = s.yPx,
                    halfPx = min(0.5 * t.sizePx + marginPx, 2.5 * t.sizePx),
                    windowRadiusPx = max(6.0, 0.6 * t.sizePx),
                    hueDeg = color.hueDeg,
                ),
            )
        }
        return requests
    }

    /**
     * The ball of track [id] was found at this position in the frame at [tSec] (the current frame or an earlier one).
     * Corrects the filter as of that frame and re-predicts to now. Ignored if the track restarted after that frame.
     */
    fun applyBlob(
        id: Int,
        xPx: Double,
        yPx: Double,
        tSec: Double,
    ) {
        val t = tracksList.find { it.id == id && it.life == Life.ACTIVE }
        if (t == null || tSec > nowSec + EPS) return
        val lagSec = max(0.0, nowSec - tSec)
        if (t.history.none { it.tSec <= tSec + EPS }) return // older than the last restart
        val offPathPx = pastDistance(t, xPx, yPx, lagSec)

        fun ignored(reason: BlobIgnoreReason) {
            onEvent?.invoke(TrackEvent.BlobIgnored(reason, nowSec, tSec, id, xPx, yPx, offPathPx))
        }
        // Something of the ball's color far from where it can be is not the ball.
        val sigma = t.kf.positionSigmaPx
        if (offPathPx > opt.blobReachSizes * t.sizePx + 4 * max(sigma.first, sigma.second)) {
            ignored(BlobIgnoreReason.REACH)
            return
        }
        if (pathBroke(t, offPathPx, opt.blobResetRadiusPx, opt.roiSigmaPx)) {
            // Not if something newer was measured since: a restart here would put the track back at an older position.
            if (tSec < t.lastMeas.tSec - EPS) return
            restartFilter(t, xPx, yPx, lagSec, RestartCause.BLOB)
        } else {
            if (!measureAt(t, xPx, yPx, lagSec, opt.roiSigmaPx, false)) {
                ignored(BlobIgnoreReason.SPEED)
                return
            }
            t.sinceRestart++
        }
        t.lastBlobSec = max(t.lastBlobSec, tSec)
        if (tSec >= t.lastMeas.tSec) t.lastMeas = TrailPoint(tSec, xPx, yPx)
    }

    /**
     * Extra association cost for a detection whose color differs from the track's: 0 within `colorFreeHueDeg`, rising
     * linearly to [gatePx] at `colorRejectHueDeg`, and infinity beyond. Unsaturated colors cost nothing.
     */
    private fun colorCostPx(
        track: ColorSample?,
        det: ColorSample?,
        gatePx: Double,
    ): Double {
        if (!opt.colorAssociation || track == null || det == null) return 0.0
        if (track.saturation < MIN_HUE_SATURATION || det.saturation < MIN_HUE_SATURATION) return 0.0
        val hueDeg = hueDistanceDeg(track.hueDeg, det.hueDeg)
        if (hueDeg <= opt.colorFreeHueDeg) return 0.0
        if (hueDeg >= opt.colorRejectHueDeg) return Double.POSITIVE_INFINITY
        return (gatePx * (hueDeg - opt.colorFreeHueDeg)) / (opt.colorRejectHueDeg - opt.colorFreeHueDeg)
    }

    /** One detector round for the frame at [detTSec] (at most the current time). */
    fun ingest(
        detTSec: Double,
        detections: List<Detection>,
    ) {
        require(detTSec.isFinite()) { "detTSec must be finite" }
        if (nowSec == Double.NEGATIVE_INFINITY) nowSec = detTSec
        // A result for a frame the tracks were not advanced to: catch up first.
        if (detTSec > nowSec) advance(detTSec)
        val lagSec = max(0.0, nowSec - detTSec)
        val points = detections.map { DetectionPoint(it) }
        val candidates = tracksList.toList()
        val cost = candidates.map { t -> associationCosts(t, points, lagSec) }
        val matchedTrack = mutableSetOf<Int>()
        val matchedPoint = mutableSetOf<Int>()
        // For the rise seed: which track took each detection, and each track's restarts before this round.
        val takenBy = mutableMapOf<Int, InternalTrack>()
        val restartsBefore = candidates.map { it.restarts }
        for ((ti, pi) in assign(cost)) {
            val t = candidates[ti]
            val p = points[pi]
            matchedTrack.add(ti)
            matchedPoint.add(pi)
            takenBy[pi] = t
            hit(t, p.xPx, p.yPx, p.d.classId, lagSec)
            t.sizePx += 0.3 * (boxSizePx(p.d) - t.sizePx)
            p.d.color?.let { t.color.add(it) }
        }
        // A second box on a ball another detection already explains is neither a lost track's ball nor a new one.
        val duplicate = mutableSetOf<Int>()
        points.forEachIndexed { pi, p ->
            if (pi in matchedPoint) return@forEachIndexed
            for (mi in matchedPoint) if (onSameBall(p, points[mi])) duplicate.add(pi)
        }
        secondChance(candidates, points, matchedTrack, matchedPoint, duplicate, lagSec, takenBy)
        candidates.forEachIndexed { ti, t -> if (ti !in matchedTrack) miss(t) }
        // With every ball accounted for, a new track needs a more convincing box.
        val cap = expectedBalls
        val birthScore =
            if (cap != null && confirmedCount() >= cap) opt.minBirthScore + opt.fullBirthBoost else opt.minBirthScore
        // Strongest first, so of two boxes on one ball the better one starts the track.
        val born = mutableListOf<Point>()
        points
            .withIndex()
            .sortedByDescending { it.value.d.score }
            .forEach { (pi, p) ->
                if (pi in matchedPoint || pi in duplicate || p.d.score < birthScore) return@forEach
                if (born.any { onSameBall(p, it) }) return@forEach
                born.add(p)
                takenBy[pi] = birth(p, detTSec, lagSec)
            }
        opts.riseSeed?.let { seedRises(it, points, duplicate, takenBy, candidates, restartsBefore, detTSec, lagSec) }
        tracksList.removeAll { t ->
            if (t.life == Life.DORMANT && nowSec - t.lastHitSec > opt.dormantTimeoutSec) {
                kill(t, DeathReason.DORMANT)
            }
            t.life == Life.DEAD
        }
    }

    /** The association cost of each detection to [t]: its distance plus the color and class costs, or infinity. */
    private fun associationCosts(
        t: InternalTrack,
        points: List<DetectionPoint>,
        lagSec: Double,
    ): DoubleArray {
        val at = if (t.life == Life.DORMANT) t.kf.state.let { Point(it.xPx, it.yPx) } else meanPoint(t, lagSec)
        // A ball resting in a hand may be thrown at any moment: the gate must reach as far as a fast throw gets
        // since the last round.
        val sinceHitSec = max(0.0, nowSec - lagSec - t.lastHitSec)
        val gate =
            when {
                t.life == Life.DORMANT -> dormantGate(t)
                t.held -> opt.gatePx + opt.maxSpeedPxPerS * sinceHitSec
                t.life == Life.TENTATIVE -> opt.gatePx + opt.tentativeReachPxPerS * sinceHitSec
                else -> opt.gatePx
            }
        val signature = knownColor(t)
        return DoubleArray(points.size) { i ->
            val p = points[i]
            val dist = distancePx(p, at)
            if (dist > gate) {
                Double.POSITIVE_INFINITY
            } else {
                dist + colorCostPx(signature, p.d.color, gate) + classCostPx(t, p.d)
            }
        }
    }

    private fun meanPoint(
        t: InternalTrack,
        lagSec: Double,
    ): Point {
        val m = t.kf.meanAt(-lagSec, !t.held)
        return Point(m.first, m.second)
    }

    /**
     * An active track that found nothing near its prediction (it was caught, or thrown, while the detector missed it)
     * may pick up a leftover detection near where it was last seen. This is what keeps an ID across a catch.
     */
    private fun secondChance(
        candidates: List<InternalTrack>,
        points: List<DetectionPoint>,
        matchedTrack: MutableSet<Int>,
        matchedPoint: MutableSet<Int>,
        duplicate: Set<Int>,
        lagSec: Double,
        takenBy: MutableMap<Int, InternalTrack>,
    ) {
        val lost = candidates.withIndex().filter { (ti, t) -> t.life == Life.ACTIVE && ti !in matchedTrack }
        val free = points.withIndex().filter { (pi, _) -> pi !in matchedPoint && pi !in duplicate }
        val cost = lost.map { (_, t) -> DoubleArray(free.size) { fi -> lostCostPx(t, free[fi].value) } }
        for ((li, fi) in assign(cost)) {
            val l = lost[li]
            val f = free[fi]
            matchedTrack.add(l.index)
            matchedPoint.add(f.index)
            takenBy[f.index] = l.value
            hit(l.value, f.value.xPx, f.value.yPx, f.value.d.classId, lagSec, true)
            f.value.d.color
                ?.let { l.value.color.add(it) }
        }
    }

    /** The cost of a lost track taking the leftover detection [p] near where it was last seen. */
    private fun lostCostPx(
        t: InternalTrack,
        p: DetectionPoint,
    ): Double {
        val dist = distancePx(p, t.lastHit)
        val reachPx =
            min(
                opt.dormantGatePx + speedOf(t.kf.state) * max(0.0, nowSec - t.lastHitSec),
                opt.maxReachPx,
            )
        if (dist > reachPx) return Double.POSITIVE_INFINITY
        val classCost = classCostPx(t, p.d)
        // Another ball's color is not this ball coming back, however near it is.
        val signature = knownColor(t)
        return if (colorCostPx(signature, p.d.color, reachPx).isFinite()) dist + classCost else Double.POSITIVE_INFINITY
    }

    /**
     * The filter had the ball rising fast (twice `heldSpeedPxPerS`) within the time gravity takes to slow it to a stop
     * and bring it back to `heldSpeedPxPerS` below the apex: the ball is at the top of a throw, not at rest.
     */
    private fun risingRecently(t: InternalTrack): Boolean {
        val windowSec = (4.5 * opt.heldSpeedPxPerS) / max(gPxPerS2, 1.0)
        return nowSec - t.lastRisingSec <= windowSec
    }

    /** Changes the ball count in play (`expectedBalls`); null removes the cap. */
    fun setExpectedBalls(balls: Int?) {
        require(balls == null || balls >= 1) { "expectedBalls must be a positive integer" }
        expectedBalls = balls
    }

    /** Confirmed balls: active tracks and held (dormant) ones. */
    private fun confirmedCount(): Int = tracksList.count { it.life == Life.ACTIVE || it.life == Life.DORMANT }

    private fun hit(
        t: InternalTrack,
        xPx: Double,
        yPx: Double,
        classId: Int,
        lagSec: Double,
        restart: Boolean = false,
    ) {
        val cause = measureOrBreak(t, xPx, yPx, lagSec, restart)
        if (cause == null) t.sinceRestart++ else restartFilter(t, xPx, yPx, lagSec, cause)
        if (t.life == Life.DORMANT) {
            t.tSec = nowSec
            t.life = Life.ACTIVE
        }
        t.hits++
        // The box that confirms a track counts for its class before the ID is chosen.
        t.classId = classId
        vote(t, classId)
        if (t.life == Life.TENTATIVE && t.hits >= opt.confirmHits) {
            t.life = Life.ACTIVE
            t.id = claimId(t) // only confirmed tracks use up an ID
        }
        t.missedRounds = 0
        t.lastHitSec = nowSec - lagSec
        t.lastHit = Point(xPx, yPx)
        t.lastMeas = TrailPoint(t.lastHitSec, xPx, yPx)
        updateHeld(t, xPx, yPx)
    }

    /**
     * Corrects the track's filter with a matched detection and returns null, or returns why the filter has to restart
     * on the detection instead (it is then left as it was).
     */
    private fun measureOrBreak(
        t: InternalTrack,
        xPx: Double,
        yPx: Double,
        lagSec: Double,
        restart: Boolean,
    ): RestartCause? {
        // The ball moved while unseen.
        if (t.life == Life.DORMANT) return RestartCause.DORMANT
        // A throw or a catch (or a hand that moved): the current motion model no longer holds.
        val offPathPx = pastDistance(t, xPx, yPx, lagSec)
        val sigmaPx = opts.filter.measurementSigmaPx
        if (restart || pathBroke(t, offPathPx, opt.resetRadiusPx, sigmaPx)) return RestartCause.DETECTION
        // Would need an impossible speed to be this ball: the detection is right, the model is not.
        return if (measureAt(t, xPx, yPx, lagSec, null, true)) null else RestartCause.SPEED
    }

    /** A dormant ball may have been thrown: its gate grows with the time unseen (capped). */
    private fun dormantGate(t: InternalTrack): Double {
        val ageSec = min(max(0.0, nowSec - t.lastHitSec), DORMANT_REACH_SEC)
        return opt.dormantGatePx + opt.reachSpeedPxPerS * ageSec
    }

    /**
     * Restart a track's filter on a detection from [lagSec] ago (the motion model just broke), then advance it to now.
     * When the last detection was recent, the velocity is guessed from the two positions (loosely: the motion changed).
     */
    private fun restartFilter(
        t: InternalTrack,
        xPx: Double,
        yPx: Double,
        lagSec: Double,
        cause: RestartCause,
    ) {
        t.history.clear() // snapshots from before the restart no longer describe this filter
        val before = t.kf.state
        // A restart far from the path is probably another ball: its heights do not belong in the gravity window.
        if (distancePx(Point(xPx, yPx), Point(before.xPx, before.yPx)) > opt.trailBreakPx) t.flight.clear()
        val dtSec = nowSec - lagSec - t.lastMeas.tSec
        val vxGuess = (xPx - t.lastMeas.xPx) / dtSec
        val vyGuess = (yPx - t.lastMeas.yPx) / dtSec
        val guessedVelocity =
            dtSec > 0 && dtSec <= GUESS_WINDOW_SEC && jsHypot(vxGuess, vyGuess) <= opt.maxFlightSpeedPxPerS
        if (guessedVelocity) {
            t.kf.init(xPx, yPx, vxGuess, vyGuess, opt.restartVelocitySigmaPxPerS)
        } else {
            t.kf.init(xPx, yPx)
        }
        t.kf.predict(lagSec)
        if (!t.held) sampleFlight(t, nowSec - lagSec, yPx)
        // What was known about the old motion (at rest, how settled) no longer applies.
        t.recent.clear()
        t.held = false
        t.sinceRestart = 0
        t.restarts++
        if (onEvent != null) {
            val now = t.kf.state
            onEvent.invoke(
                TrackEvent.Restart(
                    cause = cause,
                    nowSec = nowSec,
                    tSec = nowSec - lagSec,
                    id = t.id,
                    fromXPx = before.xPx,
                    fromYPx = before.yPx,
                    toXPx = now.xPx,
                    toYPx = now.yPx,
                    vxPxPerS = now.vxPxPerS,
                    vyPxPerS = now.vyPxPerS,
                    guessedVelocity = guessedVelocity,
                ),
            )
        }
        // Start the history again here, so a result for this very frame can still be applied.
        t.history.addLast(HistoryEntry(nowSec, t.kf.snapshot()))
        // Only a real jump starts a new stroke; a small correction keeps the line continuous.
        val after = t.kf.state
        if (distancePx(Point(after.xPx, after.yPx), Point(before.xPx, before.yPx)) <= opt.trailBreakPx) return
        t.trailGap = true
        val last = t.trail.lastOrNull()
        if (last != null && abs(last.tSec - nowSec) < EPS) {
            last.xPx = after.xPx
            last.yPx = after.yPx
            last.gap = true
            t.trailGap = false
        }
    }

    /**
     * Apply a measurement of the frame [lagSec] ago: keep it with that frame's history entry, go back to the filter
     * state of that frame, apply it and everything measured since, and predict forward again. False if there is no
     * history to put it in (and [approximate] is off); with it on, a detection is applied the old, approximate way.
     */
    private fun measureAt(
        t: InternalTrack,
        xPx: Double,
        yPx: Double,
        lagSec: Double,
        sigmaPx: Double?,
        approximate: Boolean,
    ): Boolean {
        val detSec = nowSec - lagSec
        var k = -1
        t.history.forEachIndexed { i, h -> if (h.tSec <= detSec + EPS) k = i }
        val base = t.history.getOrNull(k)
        if (base == null) {
            if (!approximate) return false
            if (lagSec <= 0) {
                t.kf.update(xPx, yPx, sigmaPx)
            } else {
                t.kf.updateDelayed(xPx, yPx, lagSec, sigmaPx, !t.held)
            }
            return true
        }
        base.meas.add(Measurement(xPx, yPx, sigmaPx))
        val newest = k == t.history.size - 1 && lagSec <= 0
        val before = t.kf.snapshot()
        if (newest) {
            t.kf.update(xPx, yPx, sigmaPx) // the newest frame: no need to replay
        } else {
            replayFrom(t, k)
        }
        // Pulled to a speed no ball can have: this is another ball (or a bad blob), not a correction.
        if (speedOf(t.kf.state) > opt.maxFlightSpeedPxPerS) {
            // removeAt, not removeLast(): JDK 21's List.removeLast is missing on Android 14 and older.
            base.meas.removeAt(base.meas.lastIndex)
            if (newest) t.kf.restore(before) else replayFrom(t, k)
            return false
        }
        if (!t.held) sampleFlight(t, detSec, yPx)
        if (newest) setTrailPoint(t, base.tSec)
        return true
    }

    /** Redo the filter from history entry [k] (its state before its measurements) to now. */
    private fun replayFrom(
        t: InternalTrack,
        k: Int,
    ) {
        val first = t.history.getOrNull(k) ?: return
        t.kf.restore(first.snap)
        var at = first.tSec
        for (i in k until t.history.size) {
            val h = t.history[i]
            if (i > k) {
                t.kf.predict(h.tSec - at, !t.held)
                at = h.tSec
                h.snap = t.kf.snapshot()
            }
            for (m in h.meas) t.kf.update(m.xPx, m.yPx, m.sigmaPx)
            setTrailPoint(t, h.tSec)
        }
        if (nowSec > at) t.kf.predict(nowSec - at, !t.held)
    }

    /** A late detection changed the past: redraw the trail point of that frame from the filter. */
    private fun setTrailPoint(
        t: InternalTrack,
        tSec: Double,
    ) {
        for (i in t.trail.indices.reversed()) {
            val p = t.trail[i]
            if (p.tSec < tSec - EPS) return
            if (abs(p.tSec - tSec) < EPS) {
                val s = t.kf.state
                p.xPx = s.xPx
                p.yPx = s.yPx
                return
            }
        }
    }

    /**
     * Did the ball leave the model's path (a throw, a catch)? Only when it is off by more than the radius and by more
     * than the filter and the measurement can explain, and the filter has had a few measurements to settle.
     */
    private fun pathBroke(
        t: InternalTrack,
        offPathPx: Double,
        radiusPx: Double,
        measSigmaPx: Double,
    ): Boolean {
        if (t.sinceRestart < SETTLE_ROUNDS || offPathPx <= radiusPx) return false
        val sigma = t.kf.positionSigmaPx
        return offPathPx > opt.restartSigmas * jsHypot(sigma.first, sigma.second, measSigmaPx)
    }

    /** How far a measurement of the frame [lagSec] ago is from where the filter had the ball then. */
    private fun pastDistance(
        t: InternalTrack,
        xPx: Double,
        yPx: Double,
        lagSec: Double,
    ): Double = distancePx(Point(xPx, yPx), meanPoint(t, lagSec))

    /** A ball whose detections stay put for the hold window is resting in a hand. */
    private fun updateHeld(
        t: InternalTrack,
        xPx: Double,
        yPx: Double,
    ) {
        t.recent.addLast(TrailPoint(t.lastHitSec, xPx, yPx))
        while (t.recent.size > 2 && t.lastHitSec - t.recent[1].tSec >= opt.holdWindowSec) t.recent.removeFirst()
        val spanSec = t.lastHitSec - t.recent.first().tSec
        val n = t.recent.size
        var sx = 0.0
        var sy = 0.0
        for (p in t.recent) {
            sx += p.xPx
            sy += p.yPx
        }
        val center = Point(sx / n, sy / n)
        t.held =
            spanSec >= opt.holdWindowSec &&
            t.recent.all { distancePx(Point(it.xPx, it.yPx), center) <= opt.holdRadiusPx } &&
            // Not at the top of a throw: a ball there is nearly still too, but was just rising.
            !risingRecently(t)
        if (t.held) t.flight.clear() // at rest: the free-flight model does not apply
    }

    /**
     * Keep a measured height for the gravity fit and, every `gravityEverySec`, fit the last `gravityWindowSec`. A
     * window that holds a throw or a catch is not one parabola and is refused by the fit.
     */
    private fun sampleFlight(
        t: InternalTrack,
        tSec: Double,
        yPx: Double,
    ) {
        val estimator = gravityEstimator ?: return
        t.flight.add(FlightSample(tSec, yPx))
        var newestSec = tSec
        for (s in t.flight) newestSec = max(newestSec, s.tSec)
        t.flight.removeAll { newestSec - it.tSec > opt.gravityWindowSec }
        if (newestSec - t.lastFitSec < opt.gravityEverySec) return
        t.lastFitSec = newestSec
        val fit = fitGravity(t.flight, opts.gravityFit)
        if (fit != null && estimator.add(fit.gPxPerS2)) setGravity(estimator.gPxPerS2)
    }

    private fun setGravity(g: Double) {
        if (g == gPxPerS2) return
        gPxPerS2 = g
        for (t in tracksList) t.kf.setGravity(g)
    }

    private fun miss(t: InternalTrack) {
        t.missedRounds++
        if (t.life == Life.TENTATIVE) {
            kill(t, DeathReason.TENTATIVE)
            return
        }
        if (t.life != Life.ACTIVE) return
        val slow = speedOf(t.kf.state) < opt.heldSpeedPxPerS
        // A ball thrown straight up is slow around its apex too, and still in flight there: it was rising fast a
        // moment ago. A ball just thrown from a hand also looks slow but was falling into the hand, and going
        // dormant lets it be found again.
        val turning = slow && risingRecently(t)
        val restNow = slow && !turning && t.missedRounds >= 1
        if (t.held || restNow) {
            rest(t)
        } else if (t.missedRounds >= opt.maxMissedRounds) {
            kill(t, DeathReason.MISSED)
        }
    }

    /** The ball lies in a hand, unseen: wait for it where it is. */
    private fun rest(t: InternalTrack) {
        t.flight.clear()
        t.life = Life.DORMANT
    }

    /** Count a matched box's class; only identity classes vote, older votes fade. */
    private fun vote(
        t: InternalTrack,
        classId: Int,
    ) {
        if (classId !in identityClasses) return
        t.classVotes.replaceAll { _, w -> w * VOTE_DECAY }
        t.classVotes[classId] = (t.classVotes[classId] ?: 0.0) + 1
    }

    /** The track's color class: the majority of its votes, once they are enough and clear; else null. */
    private fun trackClass(t: InternalTrack): Int? {
        var best: Int? = null
        var bestW = 0.0
        var total = 0.0
        for ((c, w) in t.classVotes) {
            total += w
            if (w > bestW) {
                best = c
                bestW = w
            }
        }
        return if (best != null && bestW >= 2 && bestW >= 0.7 * total) best else null
    }

    /** The class that names the track's ball (its majority, else its last box's), if it names one. */
    private fun ballClass(t: InternalTrack): Int? {
        val classId = trackClass(t) ?: t.classId
        return if (classId in identityClasses) classId else null
    }

    /** What the class gate adds to matching this detection to this track (infinity: barred). */
    private fun classCostPx(
        t: InternalTrack,
        d: Detection,
    ): Double {
        if (!opt.classGate || d.score < opt.classVetoScore) return 0.0
        if (d.classId !in identityClasses) return 0.0
        val own = trackClass(t)
        return if (own != null && own != d.classId) opt.classMismatchCostPx else 0.0
    }

    /** Remember a dead confirmed track's ID, if its class names one ball. */
    private fun park(t: InternalTrack) {
        val classId = ballClass(t)
        if (opt.parkSec <= 0 || t.id <= 0 || classId == null) return
        parked.removeAll { it.classId == classId }
        parked.add(Parked(t.id, classId, nowSec))
    }

    /** The ID for a track that has just been confirmed: that of a parked track of the same class, else a new one. */
    private fun claimId(t: InternalTrack): Int {
        parked.removeAll { nowSec - it.sinceSec > opt.parkSec }
        val classId = ballClass(t)
        val i = parked.indexOfFirst { it.classId == classId }
        if (i < 0) return nextId++
        val old = parked.removeAt(i)
        onEvent?.invoke(TrackEvent.Reclaim(nowSec, old.id, old.classId, nowSec - old.sinceSec))
        return old.id
    }

    /** Ends a track: reports it, and parks its ID if its ball may come back. */
    private fun kill(
        t: InternalTrack,
        reason: DeathReason,
        v: KalmanState = t.kf.state,
    ) {
        onEvent?.invoke(
            TrackEvent.Death(
                reason = reason,
                nowSec = nowSec,
                id = t.id,
                xPx = v.xPx,
                yPx = v.yPx,
                classId = t.classId,
                speedPxPerS = speedOf(v),
                unseenSec = nowSec - lastSeenSec(t),
                lastXPx = t.lastHit.xPx,
                lastYPx = t.lastHit.yPx,
            ),
        )
        t.life = Life.DEAD
        park(t)
    }

    private fun birth(
        p: DetectionPoint,
        detTSec: Double,
        lagSec: Double,
    ): InternalTrack {
        val d = p.d
        onEvent?.invoke(TrackEvent.Birth(nowSec, p.xPx, p.yPx, d.classId))
        val kf = GravityKalman(opts.filter.copy(gPxPerS2 = gPxPerS2))
        kf.init(p.xPx, p.yPx)
        kf.predict(lagSec)
        val learner = ColorLearner()
        d.color?.let { learner.add(it) }
        val votes = linkedMapOf<Int, Double>()
        if (d.classId in identityClasses) votes[d.classId] = 1.0
        val t =
            InternalTrack(
                classId = d.classId,
                classVotes = votes,
                kf = kf,
                color = learner,
                tSec = nowSec,
                lastHitSec = detTSec,
                sizePx = boxSizePx(d),
                lastMeas = TrailPoint(detTSec, p.xPx, p.yPx),
                lastHit = Point(p.xPx, p.yPx),
            )
        tracksList.add(t)
        return t
    }

    /**
     * Android only (`riseSeed`): a box of a ball color that no steady confirmed track took (none took it, a tentative
     * one did, or a confirmed one restarted on it) may be a ball rising from a hand that the tracker lost. If the
     * color's recent boxes fit a rising parabola, the color's track is put on it now, with those boxes as its trail,
     * so the peak detector sees the rise. The track is the one that took the box if it is confirmed and of the color,
     * else the color's only confirmed track that took no box this round, else a new one, confirmed at once.
     */
    private fun seedRises(
        o: RiseSeedOptions,
        points: List<DetectionPoint>,
        duplicate: Set<Int>,
        takenBy: Map<Int, InternalTrack>,
        candidates: List<InternalTrack>,
        restartsBefore: List<Int>,
        detTSec: Double,
        lagSec: Double,
    ) {
        val newest = mutableMapOf<Int, SeedBox>()
        points.forEachIndexed { pi, p ->
            if (p.d.classId !in identityClasses || pi in duplicate) return@forEachIndexed
            val box = SeedBox(detTSec, p.xPx, p.yPx, boxSizePx(p.d))
            seedBoxes.getOrPut(p.d.classId) { ArrayDeque() }.addLast(box)
            newest[pi] = box
        }
        for (boxes in seedBoxes.values) {
            while (boxes.isNotEmpty() && detTSec - boxes.first().tSec > o.windowSec) boxes.removeFirst()
        }
        val seeded = mutableSetOf<Int>()
        for ((pi, box) in newest) {
            val classId = points[pi].d.classId
            if (classId in seeded) continue
            val taker = takenBy[pi]
            val ci = candidates.indexOfFirst { it === taker }
            val restarted = ci >= 0 && candidates[ci].restarts != restartsBefore[ci]
            if (taker != null && taker.id > 0 && taker.life == Life.ACTIVE && !restarted) continue
            // A confirmed track of another color took it: not this color's ball to move.
            if (taker != null && taker.id > 0 && ballClass(taker).let { it != null && it != classId }) continue
            val history = seedBoxes[classId]?.filter { it.tSec <= detTSec } ?: continue
            val fit = fitRise(history, box, gPxPerS2, o) ?: continue
            if (fit.apexSec < nowSec + o.minLeadSec) continue
            val target =
                if (taker != null && taker.id > 0) {
                    taker
                } else {
                    val same =
                        tracksList.filter {
                            it.id > 0 && (it.life == Life.ACTIVE || it.life == Life.DORMANT) && ballClass(it) == classId
                        }
                    val free = same.filter { s -> takenBy.values.none { it === s } }
                    // Another track of the color is following a box: two balls of one color, leave them be.
                    if (free.size != same.size || free.size > 1) continue
                    free.firstOrNull() ?: newSeedTrack(taker, points[pi], detTSec, lagSec) ?: continue
                }
            // A tentative track on this ball is the seeded one's double.
            if (taker != null && taker !== target && taker.id == 0) taker.life = Life.DEAD
            seed(target, fit, classId, o, target.id == 0)
            seeded.add(classId)
        }
        tracksList.removeAll { it.life == Life.DEAD }
    }

    /** The tentative track on [p] (made if none), confirmed at once; null when every ball is already accounted for. */
    private fun newSeedTrack(
        taker: InternalTrack?,
        p: DetectionPoint,
        detTSec: Double,
        lagSec: Double,
    ): InternalTrack? {
        val cap = expectedBalls
        if (cap != null && confirmedCount() >= cap) return null
        return taker ?: birth(p, detTSec, lagSec)
    }

    /** Puts [t] on [fit] as of now: filter, trail (the fit's boxes, from a gap) and the state of a ball in flight. */
    private fun seed(
        t: InternalTrack,
        fit: RiseFit,
        classId: Int,
        o: RiseSeedOptions,
        newTrack: Boolean,
    ) {
        t.kf.init(fit.xPx, fit.yPx, fit.vxPxPerS, fit.vyPxPerS, o.velocitySigmaPxPerS)
        t.kf.predict(max(0.0, nowSec - fit.tSec))
        t.history.clear()
        t.history.addLast(HistoryEntry(nowSec, t.kf.snapshot()))
        t.tSec = nowSec
        t.life = Life.ACTIVE
        t.classId = classId
        if (t.id == 0) {
            vote(t, classId)
            t.hits = max(t.hits, opt.confirmHits)
            t.id = claimId(t)
        }
        t.held = false
        t.recent.clear()
        t.flight.clear()
        t.restarts++
        // Not settled: the next boxes correct the seeded filter rather than restart it on a few pixels' miss.
        t.sinceRestart = 0
        t.missedRounds = 0
        t.lastRisingSec = nowSec
        val last = fit.boxes.last()
        t.lastHitSec = max(t.lastHitSec, fit.tSec)
        t.lastHit = Point(last.xPx, last.yPx)
        t.lastMeas = TrailPoint(fit.tSec, last.xPx, last.yPx)
        // The trail from the first box on is the fit's boxes; what the track drew there was another path.
        val firstSec = fit.boxes.first().tSec
        while (t.trail.isNotEmpty() && t.trail.last().tSec >= firstSec - EPS) t.trail.removeAt(t.trail.lastIndex)
        fit.boxes.forEachIndexed { i, b -> t.trail.addLast(TrailPoint(b.tSec, b.xPx, b.yPx, i == 0)) }
        t.trailGap = false
        onEvent?.invoke(TrackEvent.RiseSeed(nowSec, fit.tSec, t.id, classId, fit.boxes.size, fit.apexSec, newTrack))
    }

    private fun toView(
        t: InternalTrack,
        nowSec: Double,
    ): Track {
        val s = t.kf.state
        return Track(
            id = t.id,
            status =
                when (t.life) {
                    Life.TENTATIVE -> TrackStatus.TENTATIVE
                    Life.ACTIVE -> TrackStatus.ACTIVE
                    else -> TrackStatus.DORMANT // dead tracks are removed before anyone sees them
                },
            classId = t.classId,
            xPx = s.xPx,
            yPx = s.yPx,
            vxPxPerS = s.vxPxPerS,
            vyPxPerS = s.vyPxPerS,
            color = t.color.signature,
            sinceRestart = t.sinceRestart,
            hits = t.hits,
            missedRounds = t.missedRounds,
            coastSec = max(0.0, nowSec - lastSeenSec(t)),
            lastRisingSec = t.lastRisingSec,
            trail = t.trail,
            sizePx = t.sizePx,
            colorClassId = t.classVotes.maxByOrNull { it.value }?.key,
        )
    }

    private companion object {
        const val EPS = 1e-9
        const val HISTORY_SEC = 0.6
        const val MIN_HUE_SATURATION = 0.45
        const val DORMANT_REACH_SEC = 0.4
        const val GUESS_WINDOW_SEC = 0.15
        const val SETTLE_ROUNDS = 3
        const val VOTE_DECAY = 0.9
    }
}

/** A point in video pixels. */
open class Point(
    val xPx: Double,
    val yPx: Double,
)

/** A detection and its box center. */
class DetectionPoint(
    val d: Detection,
) : Point((d.box.x1 + d.box.x2) / 2, (d.box.y1 + d.box.y2) / 2)

private fun boxSizePx(d: Detection): Double = max(d.box.x2 - d.box.x1, d.box.y2 - d.box.y1)

private fun distancePx(
    a: Point,
    b: Point,
): Double = jsHypot(a.xPx - b.xPx, a.yPx - b.yPx)

private fun speedOf(v: KalmanState): Double = jsHypot(v.vxPxPerS, v.vyPxPerS)

/** Whether [p] is a second box on the ball at [other]: their centers are under half a ball apart. */
private fun onSameBall(
    p: DetectionPoint,
    other: Point,
): Boolean = distancePx(p, other) < 0.5 * boxSizePx(p.d)

private class Parked(
    val id: Int,
    val classId: Int,
    val sinceSec: Double,
)

/** One measurement of a ball's center, kept so it can be replayed. Null sigma: the filter's default noise. */
private class Measurement(
    val xPx: Double,
    val yPx: Double,
    val sigmaPx: Double?,
)

/** The filter at one frame: the state before any measurement of that frame, then those. */
private class HistoryEntry(
    val tSec: Double,
    var snap: KalmanSnapshot,
    val meas: MutableList<Measurement> = mutableListOf(),
)

private enum class Life { TENTATIVE, ACTIVE, DORMANT, DEAD }

private class InternalTrack(
    var classId: Int,
    /** Decayed count of the identity class of each matched box: the track's color class. */
    val classVotes: MutableMap<Int, Double>,
    val kf: GravityKalman,
    val color: ColorLearner,
    var tSec: Double,
    var lastHitSec: Double,
    var sizePx: Double,
    var lastMeas: TrailPoint,
    var lastHit: Point,
) {
    var id = 0
    var life = Life.TENTATIVE
    val history = ArrayDeque<HistoryEntry>()
    var lastBlobSec = Double.NEGATIVE_INFINITY
    var hits = 1
    var missedRounds = 0
    val trail = ArrayDeque<TrailPoint>()
    var trailGap = false
    val recent = ArrayDeque<TrailPoint>()
    var held = false
    var lastRisingSec = Double.NEGATIVE_INFINITY
    var sinceRestart = 0

    /** How many times the filter restarted (or was seeded): tells the rise seed whether a track restarted this round. */
    var restarts = 0
    val flight = mutableListOf<FlightSample>()
    var lastFitSec = Double.NEGATIVE_INFINITY
}

private fun lastSeenSec(t: InternalTrack): Double = max(t.lastHitSec, t.lastBlobSec)

/** The track's learned LED color, once it rests on enough samples to be trusted. */
private fun knownColor(t: InternalTrack): ColorSample? = if (t.color.samples >= 3) t.color.signature else null

/** The options as the manager uses them, checked, with the two that follow another option filled in. */
private class Settings(
    o: TrackManagerOptions,
) {
    val gatePx = o.gatePx
    val dormantGatePx = o.dormantGatePx
    val maxMissedRounds = o.maxMissedRounds
    val minBirthScore = o.minBirthScore
    val confirmHits = o.confirmHits
    val tentativeReachPxPerS = o.tentativeReachPxPerS
    val fullBirthBoost = o.fullBirthBoost
    val heldSpeedPxPerS = o.heldSpeedPxPerS
    val dormantTimeoutSec = o.dormantTimeoutSec
    val maxCoastSec = o.maxCoastSec
    val coastTrailSec = o.coastTrailSec
    val blobReachSizes = o.blobReachSizes
    val colorFreeHueDeg = o.colorFreeHueDeg
    val colorAssociation = o.colorAssociation
    val colorRejectHueDeg = o.colorRejectHueDeg
    val maxSpeedPxPerS = o.maxSpeedPxPerS
    val maxFlightSpeedPxPerS = o.maxFlightSpeedPxPerS
    val maxYPx = o.maxYPx
    val reachSpeedPxPerS = o.reachSpeedPxPerS
    val restartVelocitySigmaPxPerS = o.restartVelocitySigmaPxPerS
    val classGate = o.classGate
    val classVetoScore = o.classVetoScore
    val classMismatchCostPx = o.classMismatchCostPx
    val parkSec = o.parkSec
    val holdRadiusPx = o.holdRadiusPx
    val resetRadiusPx = o.resetRadiusPx
    val restartSigmas = o.restartSigmas
    val trailBreakPx = o.trailBreakPx
    val holdWindowSec = o.holdWindowSec
    val trailSec = o.trailSec
    val roiSigmaPx = o.roiSigmaPx
    val gravityWindowSec = o.gravityWindowSec
    val gravityEverySec = o.gravityEverySec
    val maxReachPx = o.maxReachPx ?: (6 * o.dormantGatePx)
    val blobResetRadiusPx = o.blobResetRadiusPx ?: o.resetRadiusPx

    companion object {
        /** The options, checked: an [IllegalArgumentException] naming the first bad one. */
        fun resolve(o: TrackManagerOptions): Settings {
            val s = Settings(o)
            requireNumbers(
                linkedMapOf(
                    "gatePx" to s.gatePx,
                    "dormantGatePx" to s.dormantGatePx,
                    "maxMissedRounds" to s.maxMissedRounds.toDouble(),
                    "dormantTimeoutSec" to s.dormantTimeoutSec,
                    "maxCoastSec" to s.maxCoastSec,
                    "heldSpeedPxPerS" to s.heldSpeedPxPerS,
                    "trailSec" to s.trailSec,
                    "holdRadiusPx" to s.holdRadiusPx,
                    "holdWindowSec" to s.holdWindowSec,
                    "resetRadiusPx" to s.resetRadiusPx,
                    "blobResetRadiusPx" to s.blobResetRadiusPx,
                    "roiSigmaPx" to s.roiSigmaPx,
                    "gravityWindowSec" to s.gravityWindowSec,
                    "gravityEverySec" to s.gravityEverySec,
                ),
            )
            requireNumbers(
                linkedMapOf(
                    "fullBirthBoost" to s.fullBirthBoost,
                    "parkSec" to s.parkSec,
                    "restartSigmas" to s.restartSigmas,
                ),
                allowZero = true,
            )
            return s
        }
    }
}
