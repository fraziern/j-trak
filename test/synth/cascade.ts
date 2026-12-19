/**
 * Synthetic juggling trajectories (SPEC 2.1, 7.2): an N-ball pattern with exact ground truth, so
 * the tracker and peak detector can be tested in public without private footage (D12). Pure.
 *
 * Coordinates are unmirrored video pixels, y down, so gravity is a positive `gPxPerS2` and a
 * ball's apex is its smallest y. The throw is a parabola from hand height back to hand height:
 * the apex is exactly halfway in time and x, `gPxPerS2 * flightSec² / 8` above the hands.
 *
 * Patterns (`pattern`; by default an odd ball count is a cascade, an even one a fountain):
 * - `cascade`: odd count. The hands throw in turn, one throw a beat, and each throw lands in
 *   the other hand. Every apex is over the center line.
 * - `fountain`: even count. The hands throw in turn as in a cascade, but each ball lands in the
 *   hand it left, so apexes are over the two hands, one side each.
 * - `sync`: even count. Both hands throw at the same moment every two beats, balls landing in
 *   the hand they left: two apexes at once, one over each hand.
 *
 * Simplifications: a held ball sits exactly at its hand's point (balls in one hand are not
 * stacked), and before the first throw ball i waits in hand i % 2, so balls share a hand at the
 * start. The throws must stay inside the frame (apex y ≥ 0), which the defaults allow for up to
 * 5 balls (5 barely: apex at y ≈ 2 px); more needs a lower beat or gravity.
 *
 * Ball colors are the labeler's balls (`src/detect/ballClasses.json`), so a box's class id is
 * the model's (and the labeler's) id for that color.
 */
import ballClasses from '../../src/detect/ballClasses.json';
import type { Detection } from '../../src/detect/types';

/** A ball name from ballClasses.json (red, green, blue, unknown, purple, white, lightblue). */
export type BallColor = string;

export type PatternKind = 'cascade' | 'fountain' | 'sync';

export interface CascadeOptions {
  /** Odd, at least 3 for a cascade; even, at least 2 for a fountain or sync. Default 3. */
  balls?: number;
  /** Default: `cascade` for an odd ball count, `fountain` for an even one. */
  pattern?: PatternKind;
  /** Gravity in video pixels per second squared. Default 2400. */
  gPxPerS2?: number;
  /** Frames per second of the sampled frames. Default 60. */
  fps?: number;
  /** Length of the run. Default 10 s. */
  durationSec?: number;
  /** Time between throws. Default 0.28 s. */
  beatSec?: number;
  /** How long a ball is held between catch and throw, in beats (0 ≤ dwell < balls). Default 0.4. */
  dwellBeats?: number;
  /** Distance between the hands. Default 300 px. */
  handSeparationPx?: number;
  /** x of the point between the hands. Default 640. */
  centerXPx?: number;
  /** y of the hands. Default 500. */
  handYPx?: number;
  /** One color per ball; by default red, green, blue, purple, lightblue in turn. */
  colors?: readonly BallColor[];
}

export interface BallState {
  id: number;
  color: BallColor;
  xPx: number;
  yPx: number;
  /** In the air (not held in a hand). */
  inFlight: boolean;
}

export interface SynthFrame {
  index: number;
  tSec: number;
  balls: BallState[];
}

/** One apex: the exact, analytic peak of a throw. */
export interface Peak {
  ballId: number;
  tSec: number;
  xPx: number;
  yPx: number;
}

export interface Cascade {
  options: Required<CascadeOptions>;
  /** Time one throw spends in the air. */
  flightSec: number;
  frames: SynthFrame[];
  /** Every apex inside the run, by time. */
  peaks: Peak[];
  /** Where ball `id` is at `tSec`. */
  stateAt(id: number, tSec: number): BallState;
}

const defaultColors: readonly BallColor[] = ['red', 'green', 'blue', 'purple', 'lightblue'];

function withDefaults(opts: CascadeOptions): Required<CascadeOptions> {
  const balls = opts.balls ?? 3;
  const o: Required<CascadeOptions> = {
    balls,
    pattern: opts.pattern ?? (balls % 2 === 1 ? 'cascade' : 'fountain'),
    gPxPerS2: opts.gPxPerS2 ?? 2400,
    fps: opts.fps ?? 60,
    durationSec: opts.durationSec ?? 10,
    beatSec: opts.beatSec ?? 0.28,
    dwellBeats: opts.dwellBeats ?? 0.4,
    handSeparationPx: opts.handSeparationPx ?? 300,
    centerXPx: opts.centerXPx ?? 640,
    handYPx: opts.handYPx ?? 500,
    colors:
      opts.colors ??
      Array.from({ length: balls }, (_, i) => defaultColors[i % defaultColors.length] ?? 'unknown'),
  };
  if (!['cascade', 'fountain', 'sync'].includes(o.pattern)) {
    throw new RangeError(`unknown pattern ${JSON.stringify(o.pattern)}`);
  }
  if (o.pattern === 'cascade') {
    if (!Number.isInteger(balls) || balls < 3 || balls % 2 === 0) {
      throw new RangeError(`a cascade needs an odd ball count of at least 3, got ${String(balls)}`);
    }
  } else if (!Number.isInteger(balls) || balls < 2 || balls % 2 === 1) {
    throw new RangeError(
      `a ${o.pattern} needs an even ball count of at least 2, got ${String(balls)}`,
    );
  }
  if (o.colors.length !== balls) throw new RangeError('colors needs one entry per ball');
  for (const color of o.colors) {
    if (!ballClasses.includes(color)) throw new RangeError(`unknown ball color ${color}`);
  }
  for (const [name, value] of [
    ['gPxPerS2', o.gPxPerS2],
    ['fps', o.fps],
    ['durationSec', o.durationSec],
    ['beatSec', o.beatSec],
  ] as const) {
    if (!(value > 0)) throw new RangeError(`${name} must be positive, got ${String(value)}`);
  }
  if (!(o.handSeparationPx >= 0)) throw new RangeError('handSeparationPx must be ≥ 0');
  if (!(o.dwellBeats >= 0 && o.dwellBeats < balls)) {
    throw new RangeError(
      `dwellBeats must be in [0, ${String(balls)}), got ${String(o.dwellBeats)}`,
    );
  }
  const flightSec = (balls - o.dwellBeats) * o.beatSec;
  const apexYPx = o.handYPx - (o.gPxPerS2 * flightSec * flightSec) / 8;
  if (apexYPx < 0) {
    throw new RangeError(
      `throws would leave the frame (apex y ${apexYPx.toFixed(0)} px): raise handYPx or lower gPxPerS2, beatSec or the ball count`,
    );
  }
  return o;
}

export function generateCascade(opts: CascadeOptions = {}): Cascade {
  const o = withDefaults(opts);
  const sync = o.pattern === 'sync';
  const flightSec = (o.balls - o.dwellBeats) * o.beatSec;
  const periodSec = o.balls * o.beatSec; // one ball's time between throws
  const handX = (hand: number): number =>
    o.centerXPx + (hand === 0 ? -o.handSeparationPx / 2 : o.handSeparationPx / 2);
  const vy0 = (-o.gPxPerS2 * flightSec) / 2; // up (negative y), so it returns to hand height

  const colorOf = (id: number): BallColor => o.colors[id] ?? 'unknown';
  /** When ball `id` first leaves its hand: in turn, or in pairs two beats apart for sync. */
  const firstThrowSec = (id: number): number => (sync ? id >> 1 : id) * (sync ? 2 : 1) * o.beatSec;
  /** The hand ball `id` throws from on its throw number `m`. */
  const throwHand = (id: number, m: number): number => (sync ? id % 2 : (id + m * o.balls) % 2);
  /** The hand it lands in: the other one in a cascade, the same one otherwise. */
  const landHand = (id: number, m: number): number =>
    o.pattern === 'cascade' ? 1 - throwHand(id, m) : throwHand(id, m);

  function stateAt(id: number, tSec: number): BallState {
    const color = colorOf(id);
    const first = firstThrowSec(id);
    if (tSec < first) {
      return { id, color, xPx: handX(id % 2), yPx: o.handYPx, inFlight: false };
    }
    const m = Math.floor((tSec - first) / periodSec);
    const throwSec = first + m * periodSec;
    const hand = throwHand(id, m);
    const land = landHand(id, m);
    const dt = tSec - throwSec;
    if (dt >= flightSec) {
      return { id, color, xPx: handX(land), yPx: o.handYPx, inFlight: false };
    }
    const u = dt / flightSec;
    return {
      id,
      color,
      xPx: handX(hand) + u * (handX(land) - handX(hand)),
      yPx: o.handYPx + vy0 * dt + 0.5 * o.gPxPerS2 * dt * dt,
      inFlight: true,
    };
  }

  const frameCount = Math.floor(o.durationSec * o.fps) + 1;
  const frames: SynthFrame[] = Array.from({ length: frameCount }, (_, index) => {
    const tSec = index / o.fps;
    return { index, tSec, balls: Array.from({ length: o.balls }, (_, id) => stateAt(id, tSec)) };
  });

  const peaks: Peak[] = [];
  for (let id = 0; id < o.balls; id++) {
    for (let m = 0; ; m++) {
      const throwSec = firstThrowSec(id) + m * periodSec;
      const tSec = throwSec + flightSec / 2;
      if (tSec > o.durationSec) break;
      peaks.push({
        ballId: id,
        tSec,
        xPx: (handX(throwHand(id, m)) + handX(landHand(id, m))) / 2,
        yPx: o.handYPx - (o.gPxPerS2 * flightSec * flightSec) / 8,
      });
    }
  }
  peaks.sort((a, b) => a.tSec - b.tSec || a.ballId - b.ballId);

  return { options: o, flightSec, frames, peaks, stateAt };
}

export interface ObserveOptions {
  /** Gaussian noise on each box center, per axis. Default 0. */
  noiseSigmaPx?: number;
  /** Chance each detection is missed. Default 0. */
  dropProb?: number;
  /** The detector only runs on every Nth frame (SPEC 1.5). Default 1. */
  everyFrames?: number;
  /** Box half-size. Default 10 px. */
  ballRadiusPx?: number;
  /** Also detect held balls (the real model does when a ball is visible in a hand). Default true. */
  detectHeld?: boolean;
  /** Seed for the noise and drops, so a test run is repeatable. Default 1. */
  seed?: number;
  /**
   * Plain (unlit) balls: the detector gives no color, so every box is class `unknown`, as for the
   * balls labeled unknown. Identity then comes from motion alone. Default false.
   */
  plainBalls?: boolean;
}

/** Deterministic uniform [0, 1) generator (mulberry32). */
export function seededRandom(seed: number): () => number {
  let a = seed >>> 0;
  return () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

/**
 * What a detector would report for each frame: boxes with noise, dropped detections and a
 * lower cadence. `result[i]` belongs to `frames[i]`; frames the detector skips are empty.
 */
export function observe(frames: readonly SynthFrame[], opts: ObserveOptions = {}): Detection[][] {
  const sigma = opts.noiseSigmaPx ?? 0;
  const dropProb = opts.dropProb ?? 0;
  const every = opts.everyFrames ?? 1;
  const r = opts.ballRadiusPx ?? 10;
  const detectHeld = opts.detectHeld ?? true;
  const seed = opts.seed ?? 1;
  const plain = opts.plainBalls ?? false;
  const unknownClass = ballClasses.indexOf('unknown');
  if (!(sigma >= 0)) throw new RangeError('noiseSigmaPx must be ≥ 0');
  if (!(r > 0)) throw new RangeError('ballRadiusPx must be positive');
  if (!Number.isInteger(seed)) throw new RangeError('seed must be an integer');
  const random = seededRandom(seed);
  const gaussian = (): number =>
    Math.sqrt(-2 * Math.log(1 - random())) * Math.cos(2 * Math.PI * random());
  if (!Number.isInteger(every) || every < 1)
    throw new RangeError('everyFrames must be an integer ≥ 1');
  if (!(dropProb >= 0 && dropProb <= 1)) throw new RangeError('dropProb must be in [0, 1]');

  return frames.map((frame) => {
    if (frame.index % every !== 0) return [];
    const out: Detection[] = [];
    for (const ball of frame.balls) {
      // Always draw the same numbers per ball, so changing dropProb (or detectHeld) leaves the
      // noise on the surviving detections the same for a seed: A/B runs stay comparable.
      const dropped = random() < dropProb;
      const x = ball.xPx + sigma * gaussian();
      const y = ball.yPx + sigma * gaussian();
      if (dropped || (!ball.inFlight && !detectHeld)) continue;
      out.push({
        box: { x1: x - r, y1: y - r, x2: x + r, y2: y + r },
        score: 0.9,
        classId: plain ? unknownClass : ballClasses.indexOf(ball.color),
      });
    }
    return out;
  });
}

/** Same generator; the name to use for patterns other than a cascade. */
export const generatePattern = generateCascade;
