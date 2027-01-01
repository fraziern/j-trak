/**
 * Metronome rounds (SPEC 5.10). Pure: no DOM, no clock, no audio. The metronome rewards a throw
 * *rate* close to its BPM, not throws that land on the beats, so nothing here needs the audio
 * clock: tempo comes from the throws' own apex times (media time).
 */
import { median } from '../util/median';
import { defaultBallCount, type BallCount } from './ballCount';
import { dropSec } from './drop';

export const minBpm = 40;
/** The slider's top: 7 throws/s, above what 5 balls need. */
export const maxBpm = 420;
export const defaultBpm = 120;

/**
 * The highest rate Match my throws believes before it halves it (two apexes per beat). A 3-ball
 * cascade runs about 3-5 throws/s; more balls get a bit more room (SPEC 7.1, to tune on the
 * 4- and 5-ball clips in 7.4).
 */
export const throwRateCeilingBpm = (balls: BallCount = defaultBallCount): number =>
  300 + 60 * (balls - 3);

export const clampBpm = (bpm: number): number =>
  Number.isFinite(bpm) ? Math.min(maxBpm, Math.max(minBpm, Math.round(bpm))) : defaultBpm;

export const periodSec = (bpm: number): number => 60 / bpm;

/** Throws closer together than this are one beat (two balls thrown together). */
export const sameBeatSec = 0.1;
/** Gaps in the rolling tempo. */
export const tempoWindow = 6;
/** The window's BPM may be this far from the metronome's (a fraction) to be on tempo. */
export const onTempoTolerance = 0.05;
/** Up to this far it is fast or slow; beyond it, neither. */
export const nearTempoTolerance = 0.15;
/** The window's gaps may vary at most this much (their SD over their mean) to be steady. */
export const maxSteadiness = 0.15;

export type TempoClass = 'onTempo' | 'fast' | 'slow';

export interface RollingTempo {
  bpm: number;
  /** SD of the window's gaps over their mean: 0 is perfectly even. */
  variation: number;
}

/**
 * The tempo over the last `tempoWindow` beat gaps of ascending throw times. Null with too few
 * throws, or when a drop or pause (a gap of `dropSec` or more) is inside the window.
 */
export function rollingTempo(throwTimesSec: readonly number[]): RollingTempo | null {
  const beats: number[] = [];
  for (const t of throwTimesSec) {
    const last = beats[beats.length - 1];
    if (last === undefined || t - last >= sameBeatSec) beats.push(t);
  }
  if (beats.length < tempoWindow + 1) return null;
  const recent = beats.slice(-(tempoWindow + 1));
  const gaps: number[] = [];
  for (let i = 1; i < recent.length; i++) gaps.push((recent[i] ?? 0) - (recent[i - 1] ?? 0));
  if (gaps.some((g) => g >= dropSec)) return null;
  const total = gaps.reduce((a, b) => a + b, 0);
  const meanGap = total / gaps.length;
  if (!(meanGap > 0)) return null;
  const sd = Math.sqrt(gaps.reduce((a, g) => a + (g - meanGap) ** 2, 0) / (gaps.length - 1));
  return { bpm: 60 / meanGap, variation: sd / meanGap };
}

/** How the rolling tempo stands against the metronome; null when it is far off or unknown. */
export function classifyTempo(tempo: RollingTempo | null, targetBpm: number): TempoClass | null {
  if (tempo === null || !(targetBpm > 0)) return null;
  const error = tempo.bpm / targetBpm - 1;
  if (Math.abs(error) <= onTempoTolerance && tempo.variation <= maxSteadiness) return 'onTempo';
  if (Math.abs(error) <= onTempoTolerance) return null;
  if (Math.abs(error) <= nearTempoTolerance) return error > 0 ? 'fast' : 'slow';
  return null;
}

/** Throws needed before Match my throws suggests a tempo. */
const minMarksForSuggestion = 4;
/** The rolling tempo only looks at the last few beats, so this many recent throw times are enough. */
export const maxThrowsKept = 32;

/**
 * The BPM that matches the throws between rounds: the median interval between consecutive apexes is one
 * beat. Halved while over the ball count's `throwRateCeilingBpm`; null with too few apexes.
 */
export function bpmFromApexes(
  apexTimesSec: readonly number[],
  balls: BallCount = defaultBallCount,
): number | null {
  if (apexTimesSec.length < minMarksForSuggestion) return null;
  const sorted = [...apexTimesSec].sort((a, b) => a - b);
  const gaps: number[] = [];
  for (let i = 1; i < sorted.length; i++) {
    const g = (sorted[i] ?? 0) - (sorted[i - 1] ?? 0);
    if (g >= sameBeatSec) gaps.push(g);
  }
  if (gaps.length === 0) return null;
  let bpm = 60 / median(gaps);
  const ceiling = throwRateCeilingBpm(balls);
  while (bpm > ceiling) bpm /= 2;
  return clampBpm(bpm);
}

/** Round-level numbers for the dashboard and history. */
export interface MetronomeMetrics {
  bpm: number;
  /** Mean throw tempo over the round's beats, BPM; null without 2 beats. */
  averageBpm: number | null;
  /** (averageBpm / bpm - 1) in percent; negative is slower than the metronome. */
  errorPct: number | null;
  /** Throws scored on tempo, fast and slow. */
  onTempo: number;
  fast: number;
  slow: number;
  /** Share of the round's throws that were on tempo, 0-1; null without throws. */
  onTempoShare: number | null;
  /** Mean over the round's windows of the gap variation; null without a full window. */
  variation: number | null;
}

/** Classify every throw of a round (ascending times) the way the live game did. */
export function metronomeMetrics(throwTimesSec: readonly number[], bpm: number): MetronomeMetrics {
  let onTempo = 0;
  let fast = 0;
  let slow = 0;
  const variations: number[] = [];
  for (let i = 0; i < throwTimesSec.length; i++) {
    // A window of recent throws is enough (the tempo looks at the last few beats).
    const tempo = rollingTempo(throwTimesSec.slice(Math.max(0, i + 1 - maxThrowsKept), i + 1));
    if (tempo !== null) variations.push(tempo.variation);
    const c = classifyTempo(tempo, bpm);
    if (c === 'onTempo') onTempo++;
    else if (c === 'fast') fast++;
    else if (c === 'slow') slow++;
  }
  const whole = rollingTempoOverall(throwTimesSec);
  return {
    bpm,
    averageBpm: whole,
    errorPct: whole === null ? null : (whole / bpm - 1) * 100,
    onTempo,
    fast,
    slow,
    onTempoShare: throwTimesSec.length > 0 ? onTempo / throwTimesSec.length : null,
    variation:
      variations.length > 0 ? variations.reduce((a, b) => a + b, 0) / variations.length : null,
  };
}

/** Mean BPM over every beat gap shorter than `dropSec`; null without one. */
function rollingTempoOverall(throwTimesSec: readonly number[]): number | null {
  const beats: number[] = [];
  for (const t of throwTimesSec) {
    const last = beats[beats.length - 1];
    if (last === undefined || t - last >= sameBeatSec) beats.push(t);
  }
  let count = 0;
  let total = 0;
  for (let i = 1; i < beats.length; i++) {
    const g = (beats[i] ?? 0) - (beats[i - 1] ?? 0);
    if (g < dropSec) {
      count++;
      total += g;
    }
  }
  return total > 0 ? (60 * count) / total : null;
}

/** How long a tick's visual pulse lasts, in seconds. */
export const pulseSec = 0.15;

/** 0..1: a fast attack at the tick and an ease-out over `pulseSec`; 0 outside. */
export function beatPulse(sinceBeatSec: number): number {
  if (!(sinceBeatSec >= 0) || sinceBeatSec >= pulseSec) return 0;
  const x = sinceBeatSec / pulseSec;
  return (1 - x) ** 2;
}
