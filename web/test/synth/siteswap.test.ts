import { describe, expect, it } from 'vitest';
import { generatePattern, observe } from './cascade';
import { generateSiteswap } from './siteswap';

const left = 640 - 150;
const right = 640 + 150;

describe('generateSiteswap: 534, a 4-ball pattern that crosses', () => {
  const p = generateSiteswap({ throws: [5, 3, 4], durationSec: 12 });

  it('has 4 balls, each throw landing where the siteswap says, on the beat it says', () => {
    expect(p.balls).toBe(4);
    for (const t of p.throws) {
      expect(t.fromHand).toBe(t.beat % 2);
      expect(t.toHand).toBe((t.beat + t.height) % 2);
      expect(t.throwSec).toBeCloseTo(t.beat * 0.28, 9);
      expect(t.landSec).toBeCloseTo(t.throwSec + (t.height - 0.4) * 0.28, 9);
    }
    // a ball's next throw is on the beat it lands on
    for (let id = 0; id < 4; id++) {
      const mine = p.throws.filter((t) => t.ballId === id);
      mine.slice(1).forEach((t, i) => {
        expect(t.beat).toBe((mine[i]?.beat ?? 0) + (mine[i]?.height ?? 0));
      });
    }
  });

  it('crossing throws (5, 3) peak over the center, the 4 over its own hand', () => {
    for (const peak of p.peaks) {
      const t = p.throws.find((x) => x.ballId === peak.ballId && x.throwSec < peak.tSec);
      expect(t).toBeDefined();
    }
    const byBeat = new Map(p.throws.map((t) => [t.beat, t]));
    for (const peak of p.peaks) {
      const t = [...byBeat.values()].find(
        (x) =>
          x.ballId === peak.ballId &&
          Math.abs(x.throwSec + (x.height - 0.4) * 0.14 - peak.tSec) < 1e-9,
      );
      if (t === undefined) throw new Error('peak without a throw');
      if (t.height % 2 === 1) expect(peak.xPx).toBeCloseTo(640, 9);
      else expect(peak.xPx).toBeCloseTo(t.fromHand === 0 ? left : right, 9);
    }
  });

  it('every analytic peak is the sampled apex', () => {
    const fine = generateSiteswap({ throws: [5, 3, 4], fps: 1000, durationSec: 8 });
    expect(fine.peaks.length).toBeGreaterThan(15);
    for (const peak of fine.peaks) {
      const near = fine.frames.filter((f) => Math.abs(f.tSec - peak.tSec) < 0.05);
      const top = near.reduce((a, b) =>
        (a.balls[peak.ballId]?.yPx ?? 0) <= (b.balls[peak.ballId]?.yPx ?? 0) ? a : b,
      );
      expect(Math.abs(top.tSec - peak.tSec)).toBeLessThanOrEqual(0.001);
      expect(top.balls[peak.ballId]?.yPx).toBeCloseTo(peak.yPx, 1);
      expect(top.balls[peak.ballId]?.xPx).toBeCloseTo(peak.xPx, 0);
    }
  });

  it('is continuous: no ball jumps between frames', () => {
    for (let i = 1; i < p.frames.length; i++) {
      for (let id = 0; id < 4; id++) {
        const a = p.frames[i - 1]?.balls[id];
        const b = p.frames[i]?.balls[id];
        if (a === undefined || b === undefined) throw new Error('frame missing');
        expect(Math.hypot(b.xPx - a.xPx, b.yPx - a.yPx)).toBeLessThan(30);
      }
    }
  });
});

describe('generateSiteswap: other patterns', () => {
  it('[3] is the 3-ball cascade: same apex times and positions', () => {
    const s = generateSiteswap({ throws: [3], durationSec: 10 });
    const c = generatePattern({ balls: 3, durationSec: 10 });
    expect(s.peaks.length).toBe(c.peaks.length);
    s.peaks.forEach((peak, i) => {
      expect(peak.tSec).toBeCloseTo(c.peaks[i]?.tSec ?? NaN, 9);
      expect(peak.xPx).toBeCloseTo(c.peaks[i]?.xPx ?? NaN, 9);
      expect(peak.yPx).toBeCloseTo(c.peaks[i]?.yPx ?? NaN, 9);
    });
  });

  it('[4] is the 4-ball fountain: apexes over the hands in turn', () => {
    const s = generateSiteswap({ throws: [4], durationSec: 8 });
    expect(s.balls).toBe(4);
    s.peaks.forEach((peak, i) => {
      expect(peak.xPx).toBeCloseTo(i % 2 === 0 ? left : right, 9);
    });
  });

  it('empty beats, quick passes and holds: 5 5 5 5 0, 441, 51', () => {
    const empty = generateSiteswap({ throws: [5, 5, 5, 5, 0], durationSec: 10 });
    expect(empty.balls).toBe(4);
    expect(empty.throws.every((t) => t.height === 5)).toBe(true);
    expect(empty.throws.some((t) => t.beat % 5 === 4)).toBe(false); // nothing is thrown on the 0
    const p441 = generateSiteswap({ throws: [4, 4, 1], durationSec: 6 });
    expect(p441.balls).toBe(3);
    expect(p441.peaks.every((p) => p.yPx < 500 - 100)).toBe(true); // only the 4s have an apex
    const p51 = generateSiteswap({ throws: [5, 1], durationSec: 6 });
    expect(p51.balls).toBe(3);
  });

  it('552, the 4-ball drill for 5 balls: two crossing 5s over the center and a held 2', () => {
    const p = generateSiteswap({ throws: [5, 5, 2], durationSec: 12 });
    expect(p.balls).toBe(4);
    expect(p.throws.filter((t) => t.height === 2).every((t) => t.fromHand === t.toHand)).toBe(true);
    expect(p.peaks.every((peak) => Math.abs(peak.xPx - 640) < 1e-9)).toBe(true); // 5s cross
    // the held 2 keeps its ball in the hand: it is never in flight
    for (const t of p.throws.filter((x) => x.height === 2)) {
      const mid = (t.throwSec + t.landSec) / 2;
      const ball = p.frames[Math.round(mid * 60)]?.balls[t.ballId];
      expect(ball?.inFlight).toBe(false);
    }
    // two 5s in a row, then a 2: apexes come in pairs 1 beat apart, 3 beats between the pairs
    const gaps = p.peaks.slice(1).map((peak, i) => peak.tSec - (p.peaks[i]?.tSec ?? 0));
    expect(gaps[0]).toBeCloseTo(0.28, 9);
    expect(gaps[1]).toBeCloseTo(0.28 * 2, 9);
  });

  it('balls get colors from the labeler list, and plain balls are all unknown', () => {
    const p = generateSiteswap({ throws: [5, 3, 4], durationSec: 1 });
    expect(p.frames[0]?.balls.map((b) => b.color)).toEqual(['red', 'green', 'blue', 'purple']);
    const dets = observe(p.frames, { plainBalls: true })[0] ?? [];
    expect(dets).toHaveLength(4);
    expect(dets.every((d) => d.classId === 3)).toBe(true);
  });

  it('rejects what is not a siteswap or does not fit the frame', () => {
    expect(() => generateSiteswap({ throws: [] })).toThrow(RangeError);
    expect(() => generateSiteswap({ throws: [5, 4] })).toThrow(/whole number/); // mean 4.5
    expect(() => generateSiteswap({ throws: [2, 4, 3] })).toThrow(/not a siteswap/);
    expect(() => generateSiteswap({ throws: [3, -1, 5] })).toThrow(RangeError);
    expect(() => generateSiteswap({ throws: [7] })).toThrow(/leave the frame/);
    expect(() => generateSiteswap({ throws: [3], colors: ['red'] })).toThrow(RangeError);
  });
});
