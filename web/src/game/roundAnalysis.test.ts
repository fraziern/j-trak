import { describe, expect, it } from 'vitest';
import { analyzeRound, runLengths } from './roundAnalysis';
import type { RoundThrow } from './roundLog';

const at = (tSec: number, over: Partial<RoundThrow> = {}): RoundThrow => ({
  tSec,
  segment: 0,
  side: tSec % 2 < 1 ? 'left' : 'right',
  hit: true,
  score: 10,
  xPx: 0,
  yPx: 0,
  upRadii: 0,
  outRadii: 0,
  ...over,
});

/** `n` throws 0.5 s apart from `fromSec`. */
const steady = (fromSec: number, n: number, over: Partial<RoundThrow> = {}): RoundThrow[] =>
  Array.from({ length: n }, (_, i) => at(fromSec + i * 0.5, over));

describe('runLengths', () => {
  it('splits the throws at each gap of 2 s or more', () => {
    expect(runLengths([0, 0.5, 1, 3.5, 4, 8])).toEqual([3, 2, 1]);
    expect(runLengths([])).toEqual([]);
  });

  it('keeps a gap just under 2 s inside the run', () => {
    expect(runLengths([0, 1.9, 3.8])).toEqual([3]);
  });
});

describe('analyzeRound', () => {
  it('counts drops, runs and the drop rate', () => {
    // 10 throws, a 3 s wait, 4 throws, then 4 s to the end of a 20 s round.
    const throws = [...steady(1, 10), ...steady(8.5, 4)];
    const a = analyzeRound(throws, 20);
    expect(a.drops).toBe(2);
    expect(a.dropsPerMin).toBeCloseTo(6);
    expect(a.longestRun).toBe(10);
    expect(a.meanRun).toBe(7);
  });

  it('has no drops in an unbroken round, and none to rate without throws', () => {
    const a = analyzeRound(steady(1, 20), 11);
    expect(a.drops).toBe(0);
    expect(a.dropsPerMin).toBe(0);
    expect(a.longestRun).toBe(20);
    expect(a.activeFrac).toBe(1);
    const none = analyzeRound([], 30);
    expect(none.drops).toBe(0);
    expect(none.dropsPerMin).toBeNull();
    expect(none.longestRun).toBe(0);
    expect(none.meanRun).toBeNull();
    expect(none.spreadTargetRadii).toBeNull();
    expect(none.bpm).toBeNull();
  });

  it('gives the tempo from the gaps between throws only, not the waits', () => {
    const throws = [...steady(1, 8), ...steady(20, 8)]; // 0.5 s gaps, a long wait between
    const a = analyzeRound(throws, 30);
    expect(a.bpm).toBeCloseTo(120);
    expect(a.bpmSdPct).toBeCloseTo(0);
  });

  it('measures the spread from the target and about the peaks’ own center', () => {
    // Every peak 1 radius high and 0 wide: far from the target but perfectly consistent.
    const throws = steady(1, 12, { upRadii: 1 });
    const a = analyzeRound(throws, 8);
    expect(a.spreadTargetRadii).toBeCloseTo(1);
    expect(a.spreadOwnRadii).toBeCloseTo(0);
    expect(a.heightSdRadii).toBeCloseTo(0);
    expect(a.widthSdRadii).toBeCloseTo(0);
  });

  it('splits the own spread into height and sideways parts', () => {
    const throws = steady(1, 12).map((t, i) => ({
      ...t,
      side: 'left' as const,
      upRadii: i % 2 === 0 ? 0.5 : -0.5,
      outRadii: 0,
    }));
    const a = analyzeRound(throws, 8);
    expect(a.heightSdRadii).toBeGreaterThan(0.4);
    expect(a.widthSdRadii).toBeCloseTo(0);
    expect(a.spreadOwnRadii).toBeCloseTo(a.heightSdRadii ?? NaN);
  });

  it('compares the last third with the first for accuracy and spread', () => {
    const early = steady(0, 6, { side: 'left', hit: true, upRadii: 0 });
    const late = steady(6, 6).map((t, i) => ({
      ...t,
      side: 'left' as const,
      hit: i % 2 === 0,
      upRadii: i % 2 === 0 ? 1 : -1,
    }));
    const a = analyzeRound([...early, ...late], 9);
    expect(a.accuracyChange).toBeCloseTo(-0.5);
    expect(a.spreadChange).toBeGreaterThan(0.5);
  });

  it('does not depend on the order of the throws', () => {
    const throws = [...steady(1, 10), ...steady(8.5, 4)];
    expect(analyzeRound([...throws].reverse(), 20)).toEqual(analyzeRound(throws, 20));
  });

  it('leaves the change null when a third has too few throws', () => {
    const a = analyzeRound(steady(0, 2), 30);
    expect(a.accuracyChange).toBeNull();
    expect(a.spreadChange).toBeNull();
  });
});
