import { describe, expect, it } from 'vitest';
import { seededRandom } from '../../test/synth/cascade';
import type { Peak } from '../track/peakDetector';
import type { TrailPoint } from '../track/trackManager';
import { ArcStore, buildArc, screenDirection, type Arc } from './throwArcs';

const g = 2400;
const fps = 60;
const sizePx = 50;

/**
 * One throw: at rest in a hand until `launchSec`, then a parabola from (x0, y0) with its apex
 * `apexAfterSec` later. The trail has a point per frame until `untilSec`.
 */
function throwTrail(
  opts: {
    x0?: number;
    y0?: number;
    vxPxPerS?: number;
    apexAfterSec?: number;
    launchSec?: number;
    untilSec?: number;
    noisePx?: number;
    seed?: number;
  } = {},
): { trail: TrailPoint[]; peak: Peak } {
  const x0 = opts.x0 ?? 700;
  const y0 = opts.y0 ?? 800;
  const vx = opts.vxPxPerS ?? 300;
  const apexAfter = opts.apexAfterSec ?? 0.4;
  const launch = opts.launchSec ?? 0.3;
  const until = opts.untilSec ?? launch + apexAfter + 0.05;
  const rand = seededRandom(opts.seed ?? 1);
  const noise = (): number => (opts.noisePx ?? 0) * (rand() - 0.5) * 2;
  const trail: TrailPoint[] = [];
  for (let i = 0; i / fps <= until; i++) {
    const t = i / fps;
    const dt = Math.max(0, t - launch);
    trail.push({
      tSec: t,
      xPx: x0 + vx * dt + noise(),
      yPx: y0 - g * apexAfter * dt + 0.5 * g * dt * dt + noise(),
    });
  }
  const tApex = launch + apexAfter;
  const peak: Peak = {
    trackId: 1,
    classId: 1,
    tSec: tApex,
    xPx: x0 + vx * apexAfter,
    yPx: y0 - 0.5 * g * apexAfter * apexAfter,
    detectedSec: tApex + 0.03,
    rmsPx: 1,
    samples: 20,
  };
  return { trail, peak };
}

const options = { ballSizePx: sizePx };

describe('buildArc', () => {
  it('runs from the launch to the mirror of it about the apex, along the real path', () => {
    const { trail, peak } = throwTrail();
    const arc = buildArc(peak, trail, g, options);
    expect(arc).not.toBeNull();
    if (arc === null) return;
    // Launched at 0.3 s from (700, 800): the ball in the hand before it is not on the parabola.
    expect(arc.startSec).toBeGreaterThan(0.3 - 3 / fps);
    expect(arc.startSec).toBeLessThanOrEqual(0.3 + 1 / fps);
    expect(arc.endSec).toBeCloseTo(2 * peak.tSec - arc.startSec, 9);
    const first = arc.points[0];
    const last = arc.points[arc.points.length - 1];
    expect(first?.yPx).toBeCloseTo(800, -1);
    expect(last?.yPx).toBeCloseTo(first?.yPx ?? 0, 6); // the same height back down
    expect(last?.xPx).toBeCloseTo(700 + 300 * 0.8, -1); // the catch, 0.8 s after the launch
    // The apex of the drawn curve is the peak.
    const top = Math.min(...arc.points.map((p) => p.yPx));
    expect(top).toBeGreaterThanOrEqual(peak.yPx - 1e-6);
    expect(top).toBeLessThan(peak.yPx + 15);
  });

  it('follows the throw with 2 px of noise', () => {
    const { trail, peak } = throwTrail({ noisePx: 2, seed: 7 });
    const arc = buildArc(peak, trail, g, options);
    expect(arc).not.toBeNull();
    expect(arc?.points).toHaveLength(24);
  });

  it('is left to right when the ball moves right, right to left when it moves left', () => {
    const right = throwTrail({ x0: 700, vxPxPerS: 300 });
    const left = throwTrail({ x0: 1200, vxPxPerS: -300 });
    expect(buildArc(right.peak, right.trail, g, options)?.direction).toBe('ltr');
    expect(buildArc(left.peak, left.trail, g, options)?.direction).toBe('rtl');
  });

  it('goes by the way it travels, not by which side of the picture it is on', () => {
    // On the right of the picture, but moving left.
    const { trail, peak } = throwTrail({ x0: 1500, vxPxPerS: -400 });
    expect(buildArc(peak, trail, g, options)?.direction).toBe('rtl');
  });

  it('flips the direction for a mirrored display', () => {
    expect(screenDirection('ltr', false)).toBe('ltr');
    expect(screenDirection('ltr', true)).toBe('rtl');
    expect(screenDirection('rtl', true)).toBe('ltr');
    expect(screenDirection('rtl', false)).toBe('rtl');
  });

  it('refuses a ball not seen rising, too few points, and bad gravity', () => {
    const { trail, peak } = throwTrail();
    // Only the points around and after the apex.
    const late = trail.filter((p) => p.tSec >= peak.tSec);
    expect(buildArc(peak, late, g, options)).toBeNull();
    expect(buildArc(peak, trail.slice(-3), g, options)).toBeNull();
    expect(buildArc(peak, trail, 0, options)).toBeNull();
    expect(buildArc(peak, [], g, options)).toBeNull();
  });

  it('ignores a ball resting in a hand: no flight, no arc', () => {
    const { peak } = throwTrail();
    const rest: TrailPoint[] = [];
    for (let i = 0; i < 40; i++) rest.push({ tSec: 0.3 + i / fps, xPx: 700, yPx: 800 });
    expect(buildArc(peak, rest, g, options)).toBeNull();
  });
});

function arcOf(tSec: number): Arc {
  const peak: Peak = {
    trackId: 1,
    classId: 1,
    tSec,
    xPx: 500,
    yPx: 300,
    detectedSec: tSec,
    rmsPx: 1,
    samples: 10,
  };
  return {
    peak,
    direction: 'ltr',
    points: [{ xPx: 0, yPx: 0 }],
    startSec: tSec - 0.3,
    endSec: tSec + 0.3,
  };
}

describe('ArcStore', () => {
  it('shows only counted arcs, oldest first, and clears', () => {
    const store = new ArcStore();
    store.add(arcOf(1), true);
    store.add(arcOf(2), false); // a low pass
    store.add(arcOf(3), true);
    expect(store.visible(3.1).map((f) => f.arc.peak.tSec)).toEqual([1, 3]);
    expect(store.counted().map((a) => a.peak.tSec)).toEqual([1, 3]);
    store.clear();
    expect(store.visible(10)).toEqual([]);
    expect(store.size).toBe(0);
  });

  it('is fully visible in flight, then fades out over the fade time after the catch', () => {
    const store = new ArcStore();
    store.add(arcOf(10), true); // the ball is caught at 10.3
    expect(store.visible(10.1)[0]?.alpha).toBe(1);
    expect(store.visible(10.3)[0]?.alpha).toBe(1);
    expect(store.visible(12.3, 4)[0]?.alpha).toBeCloseTo(0.5, 9);
    expect(store.visible(14.3, 4)).toEqual([]);
    expect(store.visible(20, 4)).toEqual([]);
    // Fading never touches the round's record: the dashboard still has it.
    expect(store.counted()).toHaveLength(1);
  });

  it('does not show an arc from a later time (a clip that looped)', () => {
    const store = new ArcStore();
    store.add(arcOf(30), true);
    expect(store.visible(2)).toEqual([]);
  });

  it('adds or removes an arc when the throw is scored again', () => {
    const store = new ArcStore();
    const low = arcOf(1);
    const counted = arcOf(2);
    store.add(low, false);
    store.add(counted, true);
    store.setCounted(low.peak, true); // the targets moved: now a miss
    store.setCounted(counted.peak, false); // ... and this one is now low
    expect(store.counted().map((a) => a.peak.tSec)).toEqual([1]);
    store.setCounted(arcOf(9).peak, true); // an unknown peak changes nothing
    expect(store.counted()).toHaveLength(1);
  });

  it('keeps the newest maxArcs arcs and bounds its memory', () => {
    const store = new ArcStore(3);
    for (let i = 1; i <= 20; i++) store.add(arcOf(i), true);
    expect(store.counted().map((a) => a.peak.tSec)).toEqual([18, 19, 20]);
    expect(store.size).toBe(3);
    expect(() => new ArcStore(0)).toThrow(RangeError);
  });
});
