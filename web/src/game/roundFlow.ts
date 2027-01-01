/**
 * Where the player is in a round (SPEC 5.2, 5.4, 5.12). Pure: no DOM, no clock; times are wall-clock
 * ms passed in. One phase at a time:
 *
 *   idle → starting (the Start countdown) → running → ending → over → idle
 *
 * - running: throws are scored, by a clock that runs down or, untimed (`plannedSec` 0), up;
 * - ending: the clock has stopped, and the last throws are still being scored (a peak is found a
 *   little after its apex);
 * - over: the dashboard is up, and throws are not scored.
 *
 * The caller ticks it, and does what each change means on the page.
 */
import { Countdown } from './practice';
import { sniperScaleAt } from './roundMode';

export type RoundPhase = 'idle' | 'starting' | 'running' | 'ending' | 'over';

/** What a running round's clock shows. */
export type RoundTick =
  | { timed: false; elapsedSec: number }
  /** `changed`: a new number since the last tick. `finished`: the time is up; the phase is now ending. */
  | { timed: true; secondsLeft: number; changed: boolean; finished: boolean };

export class RoundFlow {
  /** The metronome's BPM in this round, 0 for a round without it (SPEC 5.10). */
  bpm = 0;
  private phase_: RoundPhase = 'idle';
  /** The Start countdown, then a timed round's clock. */
  private readonly clock = new Countdown();
  private startSecondsLeft_ = 0;
  private plannedSec_ = 0;
  private durationSec_ = 0;
  private footageSec_ = 0;
  private startMs = 0;
  private lastTickMs = 0;
  private targetScale_ = 1;

  get phase(): RoundPhase {
    return this.phase_;
  }

  /** The number the Start countdown shows; 0 when it is not running. */
  get startSecondsLeft(): number {
    return this.startSecondsLeft_;
  }

  /** The length the round was set to, 0 for an untimed run. */
  get plannedSec(): number {
    return this.plannedSec_;
  }

  /** How long the round lasted: its length when the clock ran out, else until it was ended. */
  get durationSec(): number {
    return this.durationSec_;
  }

  /** Seconds of footage the round covered when it ended. */
  get footageSec(): number {
    return this.footageSec_;
  }

  /** The targets' radius now, as a share of their set size: under 1 late in a sniper round. */
  get targetScale(): number {
    return this.targetScale_;
  }

  /** Starts the Start countdown. */
  start(nowMs: number): void {
    this.cancel();
    this.phase_ = 'starting';
    this.clock.start(nowMs);
  }

  /** Cancels the Start countdown; any other phase goes on. */
  cancelStart(): void {
    if (this.phase_ !== 'starting') return;
    this.clock.cancel();
    this.startSecondsLeft_ = 0;
    this.phase_ = 'idle';
  }

  /** The Start countdown's tick; null when it is not running. When `finished`, `begin` the round. */
  tickStart(nowMs: number): { secondsLeft: number; changed: boolean; finished: boolean } | null {
    if (this.phase_ !== 'starting') return null;
    const state = this.clock.tick(nowMs);
    this.startSecondsLeft_ = state?.secondsLeft ?? 0;
    if (state?.finished === true) this.phase_ = 'idle';
    return state;
  }

  /** The round begins: `plannedSec` long, or untimed for 0. */
  begin(nowMs: number, plannedSec: number): void {
    this.cancelStart();
    this.phase_ = 'running';
    this.startMs = nowMs;
    this.lastTickMs = nowMs;
    this.plannedSec_ = plannedSec;
    if (plannedSec > 0) this.clock.start(nowMs, plannedSec);
  }

  /**
   * A running round's tick; null in any other phase. While `paused` (the clip is not playing) the
   * clock of a timed round stands still. `footageSec` is the footage covered so far.
   */
  tick(
    nowMs: number,
    { paused, sniper, footageSec }: { paused: boolean; sniper: boolean; footageSec: number },
  ): RoundTick | null {
    if (this.phase_ !== 'running') return null;
    if (this.plannedSec_ === 0) return { timed: false, elapsedSec: (nowMs - this.startMs) / 1000 };
    if (paused) this.clock.extend(nowMs - this.lastTickMs);
    this.lastTickMs = nowMs;
    this.updateTargetScale(nowMs, sniper); // before the tick, which stops a finished clock
    const state = this.clock.tick(nowMs);
    if (state === null) return null;
    if (state.finished) this.finish(this.plannedSec_, footageSec);
    return { timed: true, ...state };
  }

  /** Ends a running round now (a click, or the Stop button). */
  end(nowMs: number, footageSec: number): void {
    if (this.phase_ === 'running') this.finish((nowMs - this.startMs) / 1000, footageSec);
  }

  /** The last throws have been scored: the round is over. */
  close(): void {
    if (this.phase_ === 'ending') this.phase_ = 'over';
  }

  /** Back to idle from a round, in whatever phase; a Start countdown goes on. */
  cancel(): void {
    this.targetScale_ = 1;
    if (this.phase_ === 'starting') return;
    this.clock.cancel();
    this.phase_ = 'idle';
  }

  /**
   * Sizes the targets for the clock: they shrink late in a timed sniper round. Not while a round is
   * ending: its last throws are judged at the size it ended at.
   */
  updateTargetScale(nowMs: number, sniper: boolean): void {
    if (this.phase_ === 'ending') return;
    const leftMs = this.phase_ === 'running' ? this.clock.leftMs(nowMs) : null;
    this.targetScale_ = sniper && leftMs !== null ? sniperScaleAt(leftMs / 1000) : 1;
  }

  private finish(durationSec: number, footageSec: number): void {
    this.clock.cancel();
    this.durationSec_ = durationSec;
    this.footageSec_ = footageSec;
    this.phase_ = 'ending';
  }
}
