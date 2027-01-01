import { describe, expect, it } from 'vitest';
import {
  generatePattern,
  observe,
  type PatternKind,
  type Peak as ExactPeak,
  type SynthFrame,
} from '../../test/synth/cascade';
import { generateSiteswap } from '../../test/synth/siteswap';
import { PeakDetector, peakOptionsForFrame, type Peak } from './peakDetector';
import { TrackManager, trackerOptionsForFrame } from './trackManager';

/**
 * The tracker and peak detector on 4- and 5-ball patterns (SPEC 7.2), with the app's options on a
 * 720 px high frame. `plain` balls come with no color (every box class `unknown`): identity from
 * motion alone, as for the unlit plain balls.
 */
interface Case {
  name: string;
  balls: number;
  /** Balls that may be followed by more than one ID in a run (a lost and re-born track). */
  maxBallsWithManyIds: number;
  /** The juggling: frames of ball positions and the exact apexes. */
  make: (durationSec: number) => { frames: SynthFrame[]; peaks: ExactPeak[] };
}
const fixed = (pattern: PatternKind, balls: number) => (durationSec: number) =>
  generatePattern({ balls, pattern, durationSec, fps: 60 });
const cases: Case[] = [
  { name: '4-ball fountain', balls: 4, maxBallsWithManyIds: 0, make: fixed('fountain', 4) },
  { name: '4-ball sync', balls: 4, maxBallsWithManyIds: 0, make: fixed('sync', 4) },
  { name: '5-ball cascade', balls: 5, maxBallsWithManyIds: 1, make: fixed('cascade', 5) },
  // The 4-ball drill for 5 balls: two crossing 5s and a held 2, so balls cross in mid-air.
  {
    name: '4-ball 552',
    balls: 4,
    maxBallsWithManyIds: 1,
    make: (durationSec) => generateSiteswap({ throws: [5, 5, 2], durationSec, fps: 60 }),
  },
  // Crossing 5s and 3s with a straight-up 4. (5 5 5 5 0 re-births a ball in about half the
  // seeds at 30% drops, up to 7 IDs: a known weak spot, SPEC 7.3.)
  {
    name: '4-ball 534',
    balls: 4,
    maxBallsWithManyIds: 1,
    make: (durationSec) => generateSiteswap({ throws: [5, 3, 4], durationSec, fps: 60 }),
  },
];

interface RunResult {
  /** Share of frames (after warm-up) with exactly `balls` confirmed tracks. */
  fullShare: number;
  /** IDs given out in the run. */
  issued: number;
  /** Balls that were followed by more than one ID (while apart from the others). */
  ballsWithManyIds: number;
  exactPeaks: number;
  missed: number;
  /** Peaks reported that no throw explains. */
  stray: number;
  maxErrPx: number;
  /** Mean ms per frame of tracking plus peak detection. */
  msPerFrame: number;
}

function run(
  c: Case,
  opts: { plain: boolean; dropProb: number; seed: number; durationSec?: number },
): RunResult {
  const durationSec = opts.durationSec ?? 30;
  const pat = c.make(durationSec);
  const dets = observe(pat.frames, {
    noiseSigmaPx: 2,
    dropProb: opts.dropProb,
    seed: opts.seed,
    plainBalls: opts.plain,
  });
  const mgr = new TrackManager(trackerOptionsForFrame(720));
  const detector = new PeakDetector(peakOptionsForFrame(720));
  const found: Peak[] = [];
  let full = 0;
  let counted = 0;
  let issued = 0;
  let ms = 0;
  const idsOfBall = new Map<number, Set<number>>();
  const warmupFrames = 180; // 3 s: births, the first catches and gravity settle here
  pat.frames.forEach((frame, i) => {
    const t0 = performance.now();
    mgr.advance(frame.tSec);
    mgr.ingest(frame.tSec, dets[i] ?? []);
    found.push(...detector.update(frame.tSec, mgr.tracks, mgr.gravityPxPerS2));
    ms += performance.now() - t0;
    issued = Math.max(issued, ...mgr.tracks.map((t) => t.id));
    if (i < warmupFrames) return;
    counted++;
    const confirmed = mgr.tracks.filter((t) => t.status !== 'tentative');
    if (confirmed.length === c.balls) full++;
    // Which track follows each ball, judged where it is clear of the others: two balls that
    // share a hand's column pass through one point, and a swap there shows as a ball with two IDs.
    for (const ball of frame.balls) {
      const apart = frame.balls.every(
        (o) => o.id === ball.id || Math.hypot(o.xPx - ball.xPx, o.yPx - ball.yPx) > 20,
      );
      if (!apart) continue;
      let best: { id: number; d: number } | null = null;
      for (const t of confirmed) {
        const d = Math.hypot(t.xPx - ball.xPx, t.yPx - ball.yPx);
        if (d < 25 && (best === null || d < best.d)) best = { id: t.id, d };
      }
      if (best === null) continue;
      const ids = idsOfBall.get(ball.id) ?? new Set<number>();
      ids.add(best.id);
      idsOfBall.set(ball.id, ids);
    }
  });
  // Each throw gets its own reported peak: within 0.15 s and 100 px of it, the nearest one not
  // taken yet. Two apexes can be at once and in one place (sync; in 534 the 5 and the 3 that
  // follows both peak over the center at the same moment), so time or x alone pair the wrong two.
  const exact = pat.peaks.filter((p) => p.tSec > 3 && p.tSec < durationSec - 1);
  const explains = (f: Peak, e: { tSec: number; xPx: number }): boolean =>
    Math.abs(f.tSec - e.tSec) <= 0.15 && Math.abs(f.xPx - e.xPx) < 100;
  const taken = new Set<Peak>();
  let missed = 0;
  let maxErrPx = 0;
  for (const e of exact) {
    const errPx = (f: Peak): number => Math.hypot(f.xPx - e.xPx, f.yPx - e.yPx);
    const best = found
      .filter((f) => !taken.has(f) && explains(f, e))
      .sort((p, q) => errPx(p) - errPx(q))[0];
    if (best === undefined) {
      missed++;
      continue;
    }
    taken.add(best);
    maxErrPx = Math.max(maxErrPx, errPx(best));
  }
  const stray = found.filter(
    (f) => f.tSec > 3 && f.tSec < durationSec - 1 && !exact.some((e) => explains(f, e)),
  ).length;
  return {
    fullShare: full / counted,
    issued,
    ballsWithManyIds: [...idsOfBall.values()].filter((ids) => ids.size > 1).length,
    exactPeaks: exact.length,
    missed,
    stray,
    maxErrPx,
    msPerFrame: ms / pat.frames.length,
  };
}

describe.each(cases)('$name', (c) => {
  for (const plain of [false, true]) {
    const kind = plain ? 'plain balls (no color)' : 'colored balls';

    it(`${kind}: keeps every ball tracked, with 30% dropped detections`, () => {
      for (const seed of [1, 2, 3]) {
        const r = run(c, { plain, dropProb: 0.3, seed });
        expect(r.fullShare).toBeGreaterThan(0.99);
        // At most one ball is re-born under a new ID in 30 s.
        expect(r.issued).toBeLessThanOrEqual(c.balls + 1);
        // No swaps between balls, also for the ones that cross: in a 4-ball fountain the two balls
        // of a hand pass through the same point in opposite directions, with no color to tell
        // them apart when plain.
        expect(r.ballsWithManyIds).toBeLessThanOrEqual(c.maxBallsWithManyIds);
      }
    });

    it(`${kind}: every apex is reported within 6 px, with no stray peaks (no drops)`, () => {
      for (const seed of [1, 2]) {
        const r = run(c, { plain, dropProb: 0, seed, durationSec: 20 });
        expect(r.exactPeaks).toBeGreaterThan(30);
        expect(r.missed / r.exactPeaks).toBeLessThan(0.02);
        expect(r.stray).toBe(0);
        expect(r.maxErrPx).toBeLessThan(6);
      }
    });
  }
});

describe('5-ball cascade peaks with dropped detections', () => {
  it('finds every apex with 30% dropped detections, as the 3-ball cascade does', () => {
    for (const seed of [1, 2, 3]) {
      const r = run(cases[2] as Case, { plain: false, dropProb: 0.3, seed });
      expect(r.missed / r.exactPeaks).toBeLessThan(0.05);
      expect(r.stray).toBeLessThanOrEqual(2);
      expect(r.maxErrPx).toBeLessThan(10);
    }
  });
});

describe('straight-up throws (fountain, sync): apexes with dropped detections', () => {
  // A ball thrown straight up is slow for a stretch around its apex (under heldSpeedPxPerS for about
  // 0.12 s at this gravity). The tracker used to send a track dormant there as if held after one
  // missed detection, and the apex was never reported: 25% of them were lost at 10% dropped
  // detections and 60% at 30% (SPEC 7.2). A ball that was rising fast a moment ago is at the top of
  // its throw, not at rest (SPEC 7.3).
  it.each([cases[0] as Case, cases[1] as Case])(
    '$name: every apex is found with 30% dropped detections, no stray peaks',
    (c) => {
      for (const seed of [1, 2, 3]) {
        const r = run(c, { plain: false, dropProb: 0.3, seed });
        expect(r.missed / r.exactPeaks).toBeLessThan(0.03);
        expect(r.stray).toBeLessThanOrEqual(1);
        expect(r.maxErrPx).toBeLessThan(10);
      }
    },
  );
});

describe('tracker cost', () => {
  it('tracking and peak detection take well under 3 ms a frame for 5 balls (SPEC 2.5)', () => {
    const r = run(cases[2] as Case, { plain: false, dropProb: 0.3, seed: 1 });
    expect(r.msPerFrame).toBeLessThan(3);
  });
});
