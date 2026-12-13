import { describe, expect, it } from 'vitest';
import type { RoundThrow } from '../../game/roundLog';
import { changeText } from './metricsView';
import { offsetCharts, offsetPoints } from './seriesView';

const at = (tSec: number, segment = 0): RoundThrow => ({
  tSec,
  segment,
  side: 'left',
  hit: true,
  score: 50,
  xPx: 0,
  yPx: 0,
  upRadii: tSec,
  outRadii: 0,
});

describe('offsetPoints', () => {
  it('orders by time and breaks the line at a long gap and at a loop', () => {
    const points = offsetPoints(
      [at(2), at(1), at(9), at(10, 1), at(11, 1)],
      (t) => t.upRadii,
      'left',
    );
    expect(points.map((p) => p.value)).toEqual([1, 2, 9, 10, 11]);
    expect(points.map((p) => p.run)).toEqual([0, 0, 1, 2, 2]);
  });
});

describe('offsetPoints and drops', () => {
  it('breaks a line across a drop, but not at a gap of that length on one side only', () => {
    const own = [at(1), at(4), at(7)];
    const points = offsetPoints(own, (t) => t.upRadii, 'left', [{ fromSec: 4.5, toSec: 6.8 }]);
    expect(points.map((p) => p.run)).toEqual([0, 0, 1]);
  });
});

describe('changeText', () => {
  it('is a signed whole change, empty without both numbers', () => {
    expect(changeText(0.61, 0.44, 100, ' pts')).toBe('+17 pts');
    expect(changeText(10, 53)).toBe('−43');
    expect(changeText(5.2, 5)).toBe('±0');
    expect(changeText(null, 5)).toBe('');
    expect(changeText(5, null)).toBe('');
  });
});

describe('offsetCharts', () => {
  const throws: RoundThrow[] = [
    { ...at(1), side: 'left', upRadii: 0.5, outRadii: 0.1 },
    { ...at(2), side: 'right', upRadii: -0.2, outRadii: 0.3 },
  ];
  const data = {
    throws,
    endSec: 10,
    tempo: { series: [], averageBpm: null, minBpm: null, maxBpm: null, gapsSec: [] },
    sides: ['left', 'right'] as const,
  };

  it('splits by direction: a chart each for height and sideways, a line per side', () => {
    const charts = offsetCharts(data, [], 'direction');
    expect(charts.map((c) => c.series.map((s) => s.className))).toEqual([
      ['dash-left', 'dash-right'],
      ['dash-left', 'dash-right'],
    ]);
    expect(charts[0]?.series[0]?.points.map((p) => p.value)).toEqual([0.5]);
    expect(charts[1]?.series[1]?.points.map((p) => p.value)).toEqual([0.3]);
  });

  it('draws sideways as screen right being positive, for both circles', () => {
    // `outRadii` is away from the center line: leftward for the circle on the left.
    const sideways = (sides: readonly ['left', 'right'] | readonly ['right', 'left']) =>
      offsetCharts({ ...data, sides }, [], 'direction')[1]?.series.map((s) =>
        s.points.map((p) => p.value),
      );
    expect(sideways(['left', 'right'])).toEqual([[-0.1], [0.3]]);
    // Mirrored: the video-space right circle is drawn on the left.
    expect(sideways(['right', 'left'])).toEqual([[-0.3], [0.1]]);
  });

  it('splits by side: a chart per circle with a height and a sideways line', () => {
    const charts = offsetCharts(data, [], 'side');
    expect(charts.map((c) => c.label)).toEqual(['Left circle', 'Right circle']);
    expect(charts[1]?.series.map((s) => s.className)).toEqual(['dash-up', 'dash-out']);
    expect(charts[1]?.series[0]?.points.map((p) => p.value)).toEqual([-0.2]);
  });
});
