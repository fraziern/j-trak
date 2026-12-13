import { describe, expect, it } from 'vitest';
import {
  ballCounts,
  chartScale,
  filterRounds,
  linePoints,
  roundLengths,
  sparklinePoints,
} from './historyView';
import type { RoundRecord } from '../game/history';

describe('chartScale / linePoints', () => {
  const line = (values: (number | null)[]) => ({ label: 'x', className: 'c1', values });

  it('has no scale without a value', () => {
    expect(chartScale([line([null, null])], true)).toBeNull();
  });

  it('starts at 0 when asked, and widens a data range otherwise', () => {
    expect(chartScale([line([3, 5])], true)).toEqual({ lo: 0, hi: 5 });
    const own = chartScale([line([10, 20])], false);
    expect(own?.lo).toBeCloseTo(9);
    expect(own?.hi).toBeCloseTo(21);
  });

  it('gives a flat line a range around its value', () => {
    const scale = chartScale([line([4, 4])], false);
    expect(scale && scale.hi > 4 && scale.lo < 4).toBe(true);
  });

  it('shares one scale between lines', () => {
    expect(chartScale([line([1, 2]), line([null, 8])], true)).toEqual({ lo: 0, hi: 8 });
  });

  it('puts the low value at the bottom, skips missing rounds and keeps their place', () => {
    const pts = linePoints([0, null, 10], { lo: 0, hi: 10 }, 100, 40, 4);
    expect(pts[0]).toEqual([4, 36]);
    expect(pts[1]).toBeNull();
    expect(pts[2]).toEqual([96, 4]);
  });
});

describe('roundLengths', () => {
  it('lists each planned length once, untimed first', () => {
    const r = (plannedSec: number): RoundRecord => ({
      endedAtMs: 1,
      durationSec: plannedSec,
      plannedSec,
      points: 0,
      hits: 0,
      throws: 0,
      bestStreak: 0,
    });
    expect(roundLengths([r(60), r(0), r(60), r(30)])).toEqual([0, 30, 60]);
  });
});

describe('sparklinePoints', () => {
  it('is empty for no rounds', () => {
    expect(sparklinePoints([])).toEqual([]);
  });

  it('puts the oldest at the left edge and the best at the top, on a scale from 0', () => {
    const pts = sparklinePoints([0, 50, 100], 100, 40, 4);
    expect(pts[0]).toEqual([4, 36]);
    expect(pts[1]?.[0]).toBe(50);
    expect(pts[1]?.[1]).toBeCloseTo(20);
    expect(pts[2]).toEqual([96, 4]);
  });

  it('centers a single round, and survives all zeros', () => {
    expect(sparklinePoints([10], 100, 40, 4)[0]?.[0]).toBe(50);
    const zeros = sparklinePoints([0, 0], 100, 40, 4);
    expect(zeros.every(([, y]) => y === 36)).toBe(true);
  });
});

describe('ballCounts / filterRounds', () => {
  const r = (plannedSec: number, balls?: number): RoundRecord => ({
    endedAtMs: 1,
    durationSec: plannedSec,
    plannedSec,
    points: 0,
    hits: 0,
    throws: 0,
    bestStreak: 0,
    ...(balls === undefined ? {} : { balls }),
  });
  const list = [r(60, 3), r(60, 4), { ...r(120, 4), pattern: '552' }, r(60)];
  const all = { lengthSec: null, balls: null, pattern: null };

  it('lists the ball counts kept, fewest first, ignoring rounds without one', () => {
    expect(ballCounts(list)).toEqual([3, 4]);
    expect(ballCounts([r(60)])).toEqual([]);
  });

  it('filters by length and by ball count, either or both', () => {
    expect(filterRounds(list, all)).toHaveLength(4);
    expect(filterRounds(list, { ...all, balls: 4 })).toHaveLength(2);
    expect(filterRounds(list, { ...all, lengthSec: 60, balls: 4 })).toEqual([list[1]]);
    expect(filterRounds(list, { ...all, lengthSec: 60 })).toHaveLength(3);
    expect(filterRounds(list, { ...all, balls: 5 })).toEqual([]);
  });

  it('filters by pattern, leaving out rounds without one', () => {
    expect(filterRounds(list, { ...all, pattern: '552' })).toEqual([list[2]]);
    expect(filterRounds(list, { ...all, lengthSec: 60, pattern: '552' })).toEqual([]);
  });
});
