package dev.jtrack.core.game

// Where the player is in a round (SPEC 5.2, 5.4, 5.12). Port of `src/game/roundFlow.ts`. Pure: no clock; times are
// wall-clock ms passed in. One phase at a time:
//
//   idle -> starting (the Start countdown) -> running -> ending -> over -> idle
//
// - running: throws are scored, by a clock that runs down or, untimed (`plannedSec` 0), up;
// - ending: the clock has stopped, and the last throws are still being scored (a peak is found after its apex);
// - over: the dashboard is up, and throws are not scored.
//
// The caller ticks it, and does what each change means on the screen.

enum class RoundPhase { IDLE, STARTING, RUNNING, ENDING, OVER }

/** What a running round's clock shows. */
sealed interface RoundTick {
    data class Untimed(
        val elapsedSec: Double,
    ) : RoundTick

    /** [changed]: a new number since the last tick. [finished]: the time is up; the phase is now ending. */
    data class Timed(
        val secondsLeft: Int,
        val changed: Boolean,
        val finished: Boolean,
    ) : RoundTick
}

/** What the caller knows at a tick. */
data class TickContext(
    /** The clip is not playing: a timed round's clock stands still. */
    val paused: Boolean,
    val sniper: Boolean,
    /** The footage covered so far. */
    val footageSec: Double,
)

private const val MS_PER_SEC = 1000.0

class RoundFlow {
    /** The metronome's BPM in this round, 0 for a round without it (SPEC 5.10). */
    var bpm = 0.0

    var phase = RoundPhase.IDLE
        private set

    /** The Start countdown, then a timed round's clock. */
    private val clock = Countdown()

    /** The number the Start countdown shows; 0 when it is not running. */
    var startSecondsLeft = 0
        private set

    /** The length the round was set to, 0 for an untimed run. */
    var plannedSec = 0.0
        private set

    /** How long the round lasted: its length when the clock ran out, else until it was ended. */
    var durationSec = 0.0
        private set

    /** Seconds of footage the round covered when it ended. */
    var footageSec = 0.0
        private set

    /** The targets' radius now, as a share of their set size: under 1 late in a sniper round. */
    var targetScale = 1.0
        private set
    private var startMs = 0.0
    private var lastTickMs = 0.0

    /** Starts the Start countdown, [seconds] long. */
    fun start(
        nowMs: Double,
        seconds: Double = DEFAULT_COUNTDOWN_SEC,
    ) {
        cancel()
        phase = RoundPhase.STARTING
        clock.start(nowMs, seconds)
    }

    /** Cancels the Start countdown; any other phase goes on. */
    fun cancelStart() {
        if (phase != RoundPhase.STARTING) return
        clock.cancel()
        startSecondsLeft = 0
        phase = RoundPhase.IDLE
    }

    /** The Start countdown's tick; null when it is not running. When `finished`, [begin] the round. */
    fun tickStart(nowMs: Double): CountdownTick? {
        if (phase != RoundPhase.STARTING) return null
        val state = clock.tick(nowMs)
        startSecondsLeft = state?.secondsLeft ?: 0
        if (state?.finished == true) phase = RoundPhase.IDLE
        return state
    }

    /** The round begins: [plannedSec] long, or untimed for 0. */
    fun begin(
        nowMs: Double,
        plannedSec: Double,
    ) {
        cancelStart()
        phase = RoundPhase.RUNNING
        startMs = nowMs
        lastTickMs = nowMs
        this.plannedSec = plannedSec
        if (plannedSec > 0) clock.start(nowMs, plannedSec)
    }

    /** A running round's tick; null in any other phase. While paused, the clock of a timed round stands still. */
    fun tick(
        nowMs: Double,
        context: TickContext,
    ): RoundTick? {
        if (phase != RoundPhase.RUNNING) return null
        if (plannedSec == 0.0) return RoundTick.Untimed((nowMs - startMs) / MS_PER_SEC)
        if (context.paused) clock.extend(nowMs - lastTickMs)
        lastTickMs = nowMs
        updateTargetScale(nowMs, context.sniper) // before the tick, which stops a finished clock
        val state = clock.tick(nowMs) ?: return null
        if (state.finished) finish(plannedSec, context.footageSec)
        return RoundTick.Timed(state.secondsLeft, state.changed, state.finished)
    }

    /** Ends a running round now (a click, or the Stop button). */
    fun end(
        nowMs: Double,
        footageSec: Double,
    ) {
        if (phase == RoundPhase.RUNNING) finish((nowMs - startMs) / MS_PER_SEC, footageSec)
    }

    /** The last throws have been scored: the round is over. */
    fun close() {
        if (phase == RoundPhase.ENDING) phase = RoundPhase.OVER
    }

    /** Back to idle from a round, in whatever phase; a Start countdown goes on. */
    fun cancel() {
        targetScale = 1.0
        if (phase == RoundPhase.STARTING) return
        clock.cancel()
        phase = RoundPhase.IDLE
    }

    /**
     * Sizes the targets for the clock: they shrink late in a timed sniper round. Not while a round is ending: its last
     * throws are judged at the size it ended at.
     */
    fun updateTargetScale(
        nowMs: Double,
        sniper: Boolean,
    ) {
        if (phase == RoundPhase.ENDING) return
        val leftMs = if (phase == RoundPhase.RUNNING) clock.leftMs(nowMs) else null
        targetScale = if (sniper && leftMs != null) sniperScaleAt(leftMs / MS_PER_SEC) else 1.0
    }

    private fun finish(
        durationSec: Double,
        footageSec: Double,
    ) {
        clock.cancel()
        this.durationSec = durationSec
        this.footageSec = footageSec
        phase = RoundPhase.ENDING
    }
}
