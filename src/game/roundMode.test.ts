import { describe, expect, it } from 'vitest';
import type { Peak } from '../track/peakDetector';
import { evaluatePeak } from './hits';
import { isRoundMode, sniperMinScale, sniperScaleAt, sniperShrinkSec } from './roundMode';
import { scalePair } from './targets';

describe('sniperScaleAt', () => {
  it('is full size until the last seconds', () => {
    expect(sniperScaleAt(60)).toBe(1);
    expect(sniperScaleAt(sniperShrinkSec)).toBe(1);
  });

  it('shrinks evenly to the smallest size at zero', () => {
    expect(sniperScaleAt(sniperShrinkSec / 2)).toBeCloseTo((1 + sniperMinScale) / 2);
    expect(sniperScaleAt(0)).toBe(sniperMinScale);
    expect(sniperScaleAt(-1)).toBe(sniperMinScale);
  });

  it('leaves the size alone without a time', () => {
    expect(sniperScaleAt(NaN)).toBe(1);
  });
});

describe('isRoundMode', () => {
  it('knows the three modes', () => {
    expect(['basic', 'beat', 'sniper'].every(isRoundMode)).toBe(true);
    expect(isRoundMode('zen')).toBe(false);
  });
});

describe('a shrunken target', () => {
  const pair = {
    left: { xPx: 100, yPx: 100, radiusPx: 40 },
    right: { xPx: 300, yPx: 100, radiusPx: 40 },
  };
  const peak = (xPx: number, yPx: number): Peak => ({
    trackId: 1,
    classId: 0,
    xPx,
    yPx,
    tSec: 1,
    detectedSec: 1.1,
    rmsPx: 1,
    samples: 10,
  });

  it('turns a hit near the edge into a miss, and scores by the smaller radius', () => {
    expect(evaluatePeak(peak(130, 100), pair)?.hit).toBe(true);
    const small = evaluatePeak(peak(130, 100), pair, { radiusScale: 0.5 });
    expect(small).toMatchObject({ hit: false, score: 0, radiusPx: 40, hitRadiusPx: 20 });
    expect(evaluatePeak(peak(110, 100), pair, { radiusScale: 0.5 })?.score).toBe(50);
  });

  it('keeps the low-pass line of the full-size target', () => {
    expect(evaluatePeak(peak(100, 180), pair, { radiusScale: 0.5 })?.hit).toBe(false);
    expect(evaluatePeak(peak(100, 181), pair, { radiusScale: 0.5 })).toBeNull();
  });

  it('is drawn about the same centers', () => {
    expect(scalePair(pair, 0.5).right).toEqual({ xPx: 300, yPx: 100, radiusPx: 20 });
  });
});
