/**
 * Auto-correcting the targets early in a round (SPEC 5.9). Pure: no DOM, no clock; times are
 * seconds of footage on the round timeline, positions unmirrored video pixels.
 *
 * `windowSec` after the first scored throw of a run (or as soon after as there are enough throws),
 * both targets are shifted together by how far the throws peaked from them, and the peaks measured
 * are scored again against the shifted targets. That happens once per run: a drop (`drop.ts`) before
 * the correction is taken starts the measurement over, but after it nothing more is corrected.
 */
import type { Peak } from '../track/peakDetector';
import { median } from '../util/median';
import { dropSec } from './drop';
import { evaluatePeak, type HitResult } from './hits';
import { roundThrow, type RoundThrow, type RoundTimeline } from './roundLog';
import type { TempoClass } from './metronome';
import { splitInTwo } from './practice';
import { addBonus, addResult, emptyStats, type SessionStats } from './stats';
import type { TargetPair } from './targets';

export const windowSec = 5;
/** A peak is found a little after its apex: a quiet stretch is only a drop this much later. */
export const peakLagSec = 0.4;
/** Fewest scored throws a correction is made from, when there are some on each side. */
export const minThrows = 4;
/** Fewest when they are all on one side of the center line (`oneSidedShift`). */
export const minThrowsOneSided = 8;
/** Each group of a pattern that is all on one side has at least this share of its throws... */
export const minGroupShare = 0.25;
/** ...and the groups are at least this many target radii apart; else it is one column of throws. */
export const minGroupGapRadii = 0.5;
/** A shift smaller than this many target radii is not worth moving for. */
export const minShiftRadii = 0.1;

export interface Shift {
  dxPx: number;
  dyPx: number;
}

/** A peak of the run, with what is needed to score it again. */
export interface RunPeak {
  peak: Peak;
  /** The targets it was scored against. */
  targets: TargetPair;
  /** The share of their radius it was judged against (a sniper round); 1 if not set. */
  radiusScale?: number;
  /** The apex on the round timeline, and the timeline's segment (see `RoundThrow`). */
  tSec: number;
  segment: number;
  /** Null for a peak too low to count. */
  result: HitResult | null;
  /** The throw rate against the metronome when it was thrown (SPEC 5.10); kept so a rebuild keeps the counts. */
  tempo?: TempoClass | null;
  /** Arcade bonus points this throw earned (SPEC 5.11); kept so a rebuild keeps them. */
  bonus?: number;
}

/**
 * The shift that centers the targets on the throws: each side's median offset from its target,
 * then the average of the two sides, so uneven numbers of throws do not bias it. Only hits and
 * misses count. Null with too few of them or none on one side.
 */
export function correctionShift(results: readonly HitResult[]): Shift | null {
  const left = results.filter((r) => r.side === 'left');
  const right = results.filter((r) => r.side === 'right');
  if (results.length < minThrows || left.length === 0 || right.length === 0) return null;
  const meanOfSideMedians = (of: (r: HitResult) => number): number =>
    (median(left.map(of)) + median(right.map(of))) / 2;
  return { dxPx: meanOfSideMedians((r) => r.dxPx), dyPx: meanOfSideMedians((r) => r.dyPx) };
}

/**
 * The shift for targets so far off that every throw is on one side of their center line, where
 * `correctionShift` has nothing to compare. The throws are split into a left and a right group, as
 * Suggest targets does, and the center line goes halfway between the groups' medians, the targets
 * to the median height. Null with too few throws, throws on both sides, a single column of
 * throws, or half of them hits: that is someone who does throw to one side only. The peaks must share one target pair.
 */
export function oneSidedShift(peaks: readonly RunPeak[]): Shift | null {
  const results = peaks.flatMap((p) => (p.result === null ? [] : [p.result]));
  const first = results[0];
  const targets = peaks[0]?.targets;
  if (first === undefined || targets === undefined) return null;
  if (results.length < minThrowsOneSided || results.some((r) => r.side !== first.side)) return null;
  if (results.filter((r) => r.hit).length * 2 >= results.length) return null;
  const { left, right } = splitInTwo(results.map((r) => r.peak.xPx));
  if (Math.min(left.length, right.length) < minGroupShare * results.length) return null;
  const leftXPx = median(left);
  const rightXPx = median(right);
  if (rightXPx - leftXPx < minGroupGapRadii * first.radiusPx) return null;
  return {
    dxPx: (leftXPx + rightXPx) / 2 - (targets.left.xPx + targets.right.xPx) / 2,
    dyPx: median(results.map((r) => r.dyPx)),
  };
}

export function isWorthMoving(shift: Shift, radiusPx: number): boolean {
  return Math.hypot(shift.dxPx, shift.dyPx) >= minShiftRadii * radiusPx;
}

export function translatePair(pair: TargetPair, shift: Shift): TargetPair {
  const move = (c: TargetPair['left']): TargetPair['left'] => ({
    xPx: c.xPx + shift.dxPx,
    yPx: c.yPx + shift.dyPx,
    radiusPx: c.radiusPx,
  });
  return { left: move(pair.left), right: move(pair.right) };
}

/**
 * The peaks scored again as if their targets had been `shift` from where they were (each keeps the
 * radius it was thrown at). A peak that was too low may now count, and the reverse.
 */
export function rescore(peaks: readonly RunPeak[], shift: Shift): RunPeak[] {
  return peaks.map((p) => {
    const targets = translatePair(p.targets, shift);
    const radiusScale = p.radiusScale ?? 1;
    return { ...p, targets, result: evaluatePeak(p.peak, targets, { radiusScale }) };
  });
}

/** The run's stats and dashboard throws, built afresh from its peaks (after `rescore`). */
export function rebuildRun(
  peaks: readonly RunPeak[],
  timeline: RoundTimeline,
): { stats: SessionStats; throws: RoundThrow[] } {
  let stats = emptyStats();
  const throws: RoundThrow[] = [];
  for (const { result, tSec, segment, tempo, bonus } of peaks) {
    if (result === null) continue;
    stats = addResult(stats, result, tempo ?? null);
    if (bonus !== undefined) stats = addBonus(stats, bonus);
    // The time and segment the peak had when it was thrown, not the timeline's now.
    throws.push({ ...roundThrow(result, timeline), tSec, segment });
  }
  return { stats, throws };
}

/** What `take` says: how far to move, and where in the run the peaks it measured begin. */
export interface Correction {
  shift: Shift;
  from: number;
}

/** Collects a run's peaks and says when and how far to move the targets. */
export class AutoCorrector {
  private on = false;
  /** Measuring toward a correction; false once it is taken. */
  private measuring = false;
  /** The run's one correction has been taken: nothing more is measured. */
  private corrected = false;
  private peaks: RunPeak[] = [];
  /** Index of the first peak of the current measurement. */
  private from = 0;
  /** The last scored throw since the run began or the last drop; null if none. */
  private lastThrowSec: number | null = null;

  /** A run begins. */
  arm(): void {
    this.on = true;
    this.clear();
  }

  /** The run is over, or the targets were set by hand: nothing more until the next `arm`. */
  disarm(): void {
    this.on = false;
    this.clear();
  }

  /** Forgets the peaks (the stats were reset); the measurement starts over. */
  clear(): void {
    this.measuring = this.on;
    this.peaks = [];
    this.from = 0;
    this.lastThrowSec = null;
    this.corrected = false;
  }

  /** On for this run and not yet corrected: its peaks are to be `add`ed. */
  get active(): boolean {
    return this.on && !this.corrected;
  }

  add(peak: RunPeak): void {
    if (!this.on) return;
    if (peak.result !== null) {
      // The apexes decide: this throw may come after a drop that the clock has not shown yet.
      if (this.lastThrowSec !== null && peak.tSec - this.lastThrowSec >= dropSec) this.startOver();
      this.lastThrowSec = peak.tSec;
    }
    this.peaks.push(peak);
  }

  /** At round time `nowSec`, notices a drop before the correction: the measurement starts over. */
  checkDrop(nowSec: number): void {
    if (this.lastThrowSec !== null && nowSec - this.lastThrowSec >= dropSec + peakLagSec) {
      this.startOver();
      this.lastThrowSec = null;
    }
  }

  private startOver(): void {
    if (this.corrected) return;
    this.from = this.peaks.length;
  }

  /**
   * At round time `nowSec`: null until the window has passed and there are enough throws. Then,
   * once per measurement, the correction.
   */
  take(nowSec: number): Correction | null {
    if (!this.measuring) return null;
    const measured = this.peaks.slice(this.from);
    const results = measured.flatMap((p) => (p.result === null ? [] : [p.result]));
    const first = measured.find((p) => p.result !== null);
    if (first === undefined || nowSec - first.tSec < windowSec) return null;
    const shift = correctionShift(results) ?? oneSidedShift(measured);
    if (shift === null) return null;
    this.measuring = false;
    this.corrected = true;
    return { shift, from: this.from };
  }

  /**
   * The targets moved by `shift`: scores the peaks from `from` on again. Returns those as they
   * were and as they are now, and the whole run with them replaced.
   */
  apply({ shift, from }: Correction): { before: RunPeak[]; after: RunPeak[]; run: RunPeak[] } {
    const before = this.peaks.slice(from);
    const after = rescore(before, shift);
    this.peaks = [...this.peaks.slice(0, from), ...after];
    return { before, after, run: [...this.peaks] };
  }
}
