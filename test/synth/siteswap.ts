/**
 * Synthetic juggling of any async vanilla siteswap (SPEC 7.3), with exact ground truth: the
 * patterns that cross, like the 4-ball drills for 5 balls (534, 5 5 5 5 0 ...), which `cascade.ts`
 * (cascade, fountain, sync) cannot make. Pure.
 *
 * The throws go to beats in turn, hands alternating, one a beat: beat k is thrown from hand k % 2
 * with height `throws[k % throws.length]`, landing in hand (k + h) % 2 at beat k + h. A throw of 0
 * is an empty beat, 1 a quick pass to the other hand, 2 a ball held for two beats (it stays in
 * the hand), 3 and more are thrown up. The ball count is the mean height and must be a whole
 * number. Balls get their numbers as they first appear. Same coordinates and simplifications as
 * `cascade.ts` (unmirrored pixels, y down, a held ball sits at its hand's point).
 */
import ballClasses from '../../src/detect/ballClasses.json';
import type { BallColor, BallState, Peak, SynthFrame } from './cascade';

export interface SiteswapOptions {
  /** One period of the siteswap, e.g. [5, 3, 4] or [5, 5, 5, 5, 0]. */
  throws: readonly number[];
  gPxPerS2?: number;
  fps?: number;
  durationSec?: number;
  /** Time between throws. Default 0.28 s. */
  beatSec?: number;
  /** How long a ball is held between catch and throw, in beats. Default 0.4. */
  dwellBeats?: number;
  handSeparationPx?: number;
  centerXPx?: number;
  handYPx?: number;
  /** One color per ball; by default red, green, blue, purple, lightblue in turn. */
  colors?: readonly BallColor[];
}

/** One throw of one ball. */
export interface SiteswapThrow {
  ballId: number;
  /** Beat number of the throw. */
  beat: number;
  height: number;
  throwSec: number;
  landSec: number;
  fromHand: number;
  toHand: number;
}

export interface SiteswapPattern {
  balls: number;
  throws: SiteswapThrow[];
  frames: SynthFrame[];
  /** The apex of every throw of 3 or more that falls inside the run, by time. */
  peaks: Peak[];
  options: Required<SiteswapOptions>;
}

const defaultColors: readonly BallColor[] = ['red', 'green', 'blue', 'purple', 'lightblue'];

export function generateSiteswap(opts: SiteswapOptions): SiteswapPattern {
  const s = opts.throws;
  if (s.length === 0 || !s.every((h) => Number.isInteger(h) && h >= 0)) {
    throw new RangeError('throws must be whole numbers, 0 or more');
  }
  const total = s.reduce((a, b) => a + b, 0);
  const balls = total / s.length;
  if (!Number.isInteger(balls) || balls < 1) {
    throw new RangeError(`the mean throw must be a whole number of balls, got ${String(balls)}`);
  }
  // A siteswap is valid when the landing beats (k + h) mod length are all different.
  if (new Set(s.map((h, k) => (k + h) % s.length)).size !== s.length) {
    throw new RangeError(`${s.join(',')} is not a siteswap: two throws land on one beat`);
  }
  const o: Required<SiteswapOptions> = {
    throws: s,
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
  if (o.colors.length !== balls) throw new RangeError('colors needs one entry per ball');
  for (const color of o.colors) {
    if (!ballClasses.includes(color)) throw new RangeError(`unknown ball color ${color}`);
  }
  const maxHeight = Math.max(...s);
  const flightOf = (h: number): number => (h >= 3 ? (h - o.dwellBeats) * o.beatSec : 0);
  const apexRiseOf = (h: number): number => (o.gPxPerS2 * flightOf(h) ** 2) / 8;
  if (o.handYPx - apexRiseOf(maxHeight) < 0) {
    throw new RangeError(
      `a throw of ${String(maxHeight)} would leave the frame: raise handYPx or lower gPxPerS2 or beatSec`,
    );
  }
  const handX = (hand: number): number =>
    o.centerXPx + (hand === 0 ? -o.handSeparationPx / 2 : o.handSeparationPx / 2);

  // Who throws on each beat: the ball that lands there, or a new ball while the pattern starts.
  const beats = Math.ceil(o.durationSec / o.beatSec) + 1;
  const arrivals = new Map<number, number>();
  const throws: SiteswapThrow[] = [];
  let nextBall = 0;
  for (let k = 0; k < beats; k++) {
    const h = s[k % s.length] ?? 0;
    if (h === 0) continue;
    let ballId = arrivals.get(k);
    if (ballId === undefined) {
      ballId = nextBall++;
      if (ballId >= balls) throw new RangeError('the siteswap needs more balls than its mean');
    }
    arrivals.set(k + h, ballId);
    const throwSec = k * o.beatSec;
    throws.push({
      ballId,
      beat: k,
      height: h,
      throwSec,
      landSec: throwSec + (h >= 3 ? flightOf(h) : h * o.beatSec),
      fromHand: k % 2,
      toHand: (k + h) % 2,
    });
  }
  const byBall: SiteswapThrow[][] = Array.from({ length: balls }, () => []);
  for (const t of throws) byBall[t.ballId]?.push(t);

  function stateAt(id: number, tSec: number): BallState {
    const color = o.colors[id] ?? 'unknown';
    const mine = byBall[id] ?? [];
    let current: SiteswapThrow | undefined;
    for (const t of mine) if (t.throwSec <= tSec) current = t;
    if (current === undefined) {
      const first = mine[0];
      return { id, color, xPx: handX(first?.fromHand ?? id % 2), yPx: o.handYPx, inFlight: false };
    }
    const flightSec = flightOf(current.height);
    const dt = tSec - current.throwSec;
    if (current.height < 3 || dt >= flightSec) {
      // a short pass or a hold, or landed: at the hand it is going to (the pass/hold ends there)
      return { id, color, xPx: handX(current.toHand), yPx: o.handYPx, inFlight: false };
    }
    const u = dt / flightSec;
    const vy0 = (-o.gPxPerS2 * flightSec) / 2;
    return {
      id,
      color,
      xPx: handX(current.fromHand) + u * (handX(current.toHand) - handX(current.fromHand)),
      yPx: o.handYPx + vy0 * dt + 0.5 * o.gPxPerS2 * dt * dt,
      inFlight: true,
    };
  }

  const frameCount = Math.floor(o.durationSec * o.fps) + 1;
  const frames: SynthFrame[] = Array.from({ length: frameCount }, (_, index) => {
    const tSec = index / o.fps;
    return { index, tSec, balls: Array.from({ length: balls }, (_, id) => stateAt(id, tSec)) };
  });
  const peaks: Peak[] = throws
    .filter((t) => t.height >= 3 && t.throwSec + flightOf(t.height) / 2 <= o.durationSec)
    .map((t) => ({
      ballId: t.ballId,
      tSec: t.throwSec + flightOf(t.height) / 2,
      xPx: (handX(t.fromHand) + handX(t.toHand)) / 2,
      yPx: o.handYPx - apexRiseOf(t.height),
    }))
    .sort((a, b) => a.tSec - b.tSec || a.ballId - b.ballId);
  return { balls, throws, frames, peaks, options: o };
}
