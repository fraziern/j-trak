import { describe, expect, it } from 'vitest';
import type { Peak } from '../track/peakDetector';
import {
  AutoCorrector,
  correctionShift,
  isWorthMoving,
  oneSidedShift,
  peakLagSec,
  rebuildRun,
  rescore,
  windowSec,
  type RunPeak,
} from './autoCorrect';
import { dropSec } from './drop';
import { evaluatePeak, type HitResult } from './hits';
import { RoundTimeline } from './roundLog';
import type { TargetPair } from './targets';

const pair: TargetPair = {
  left: { xPx: 400, yPx: 300, radiusPx: 50 },
  right: { xPx: 800, yPx: 300, radiusPx: 50 },
};

const peakAt = (xPx: number, yPx: number): Peak => ({
  trackId: 1,
  classId: 0,
  tSec: 0,
  detectedSec: 0,
  xPx,
  yPx,
  rmsPx: 0,
  samples: 5,
});

const runPeak = (xPx: number, yPx: number, tSec = 0): RunPeak => {
  const peak = peakAt(xPx, yPx);
  return { peak, targets: pair, tSec, segment: 0, result: evaluatePeak(peak, pair) };
};

const results = (...at: [number, number][]): HitResult[] =>
  at.flatMap(([x, y]) => {
    const r = evaluatePeak(peakAt(x, y), pair);
    return r === null ? [] : [r];
  });

describe('correctionShift', () => {
  it('is the offset common to both sides', () => {
    const shift = correctionShift(results([430, 320], [430, 320], [830, 320], [830, 320]));
    expect(shift).toEqual({ dxPx: 30, dyPx: 20 });
  });

  it('leaves the center alone when the throws are only narrower than the targets', () => {
    const shift = correctionShift(results([420, 300], [420, 300], [780, 300], [780, 300]));
    expect(shift).toEqual({ dxPx: 0, dyPx: 0 });
  });

  it('weighs the sides equally and ignores a stray throw', () => {
    const shift = correctionShift(
      results([400, 310], [400, 310], [400, 310], [400, 310], [400, 100], [800, 330]),
    );
    expect(shift).toEqual({ dxPx: 0, dyPx: 20 });
  });

  it('needs enough throws, on both sides', () => {
    expect(correctionShift(results([400, 300], [800, 300], [800, 300]))).toBeNull();
    expect(correctionShift(results([800, 300], [800, 300], [800, 300], [800, 300]))).toBeNull();
  });
});

describe('oneSidedShift', () => {
  /** `n` throws in turn at each of the x positions, all left of the center line (600). */
  const thrown = (n: number, ...xs: number[]): RunPeak[] =>
    Array.from({ length: n }, (_, i) => runPeak(xs[i % xs.length] ?? 0, 320));

  it('centers the targets on a pattern that is all on one side', () => {
    expect(oneSidedShift(thrown(8, 300, 500))).toEqual({ dxPx: -200, dyPx: 20 });
    expect(oneSidedShift(thrown(8, 700, 900))).toEqual({ dxPx: 200, dyPx: 20 });
  });

  it('needs more throws, and leaves throws on both sides to correctionShift', () => {
    expect(oneSidedShift(thrown(7, 300, 500))).toBeNull();
    expect(oneSidedShift(thrown(8, 400, 800))).toBeNull();
    expect(oneSidedShift([])).toBeNull();
  });

  it('does not move for one column of throws, with or without a stray', () => {
    expect(oneSidedShift(thrown(12, 465, 485))).toBeNull();
    expect(oneSidedShift([...thrown(9, 470), runPeak(590, 320)])).toBeNull();
  });

  it('does not move when half of the throws hit', () => {
    expect(oneSidedShift(thrown(8, 400, 500))).toBeNull();
    expect(oneSidedShift(thrown(9, 500, 400))).not.toBeNull(); // 4 of 9
  });

  it('moves large targets early: throws of a real 4-ball round (2026-12-28)', () => {
    const targets: TargetPair = {
      left: { xPx: 556, yPx: 254, radiusPx: 114 },
      right: { xPx: 785, yPx: 254, radiusPx: 114 },
    };
    const xy = [
      [1024, 318],
      [888, 353],
      [975, 311],
      [879, 335],
      [985, 274],
      [854, 336],
      [965, 254],
      [897, 322],
    ] as const;
    const shift = oneSidedShift(
      xy.map(([x, y]) => {
        const peak = peakAt(x, y);
        return { ...runPeak(x, y), targets, result: evaluatePeak(peak, targets) };
      }),
    );
    expect(shift).toEqual({ dxPx: 261.25, dyPx: 66 });
  });
});

describe('isWorthMoving', () => {
  it('ignores a tiny shift', () => {
    expect(isWorthMoving({ dxPx: 3, dyPx: 3 }, 50)).toBe(false);
    expect(isWorthMoving({ dxPx: 0, dyPx: 5 }, 50)).toBe(true);
  });
});

describe('rescore', () => {
  it('scores every peak against the shifted targets, in both directions', () => {
    // Low enough to be ignored before; high enough above to count before and not after.
    const low = runPeak(400, 420);
    const high = runPeak(800, 230);
    expect(low.result).toBeNull();
    expect(high.result?.hit).toBe(false);
    const [lowAfter, highAfter] = rescore([low, high], { dxPx: 0, dyPx: 100 });
    expect(lowAfter?.result?.hit).toBe(true);
    expect(highAfter?.result?.dyPx).toBe(-170);
    const [highUp] = rescore([runPeak(800, 390)], { dxPx: 0, dyPx: -100 });
    expect(highUp?.result).toBeNull();
  });
});

describe('rescore with other radii, and rebuildRun', () => {
  it('keeps each throw’s radius, time and segment, and counts streaks afresh', () => {
    const small: TargetPair = {
      left: { ...pair.left, radiusPx: 20 },
      right: { ...pair.right, radiusPx: 20 },
    };
    const peak = peakAt(400, 330);
    const thrownSmall: RunPeak = {
      ...runPeak(400, 330, 1),
      targets: small,
      result: evaluatePeak(peak, small),
    };
    const after = rescore([thrownSmall, { ...runPeak(800, 330, 2), segment: 1 }], {
      dxPx: 0,
      dyPx: 30,
    });
    expect(after.map((p) => p.result?.radiusPx)).toEqual([20, 50]);
    const { stats, throws } = rebuildRun(after, new RoundTimeline());
    expect(stats).toMatchObject({ scored: 2, hits: 2, bestStreak: 2 });
    expect(throws.map((t) => [t.tSec, t.segment])).toEqual([
      [1, 0],
      [2, 1],
    ]);
  });
});

describe('AutoCorrector', () => {
  /** Four scored throws, 0.5 s apart from `tSec`, `dyPx` below the targets. */
  const throws = (a: AutoCorrector, tSec: number, dyPx = 20): void => {
    [400, 800, 400, 800].forEach((x, i) => {
      a.add(runPeak(x, 300 + dyPx, tSec + 0.5 * i));
    });
  };
  /** A throw every second from `fromSec` through `toSec`, alternating sides, so there is no drop. */
  const keepThrowing = (a: AutoCorrector, fromSec: number, toSec: number, dyPx = 20): void => {
    for (let t = fromSec; t <= toSec; t++) a.add(runPeak(t % 2 === 0 ? 400 : 800, 300 + dyPx, t));
  };

  it('waits for the window after the first scored throw, then fires once', () => {
    const a = new AutoCorrector();
    a.arm();
    a.add(runPeak(400, 900, 0)); // too low: does not start the window
    throws(a, 2);
    keepThrowing(a, 4, 7);
    expect(a.take(2 + windowSec - 0.1)).toBeNull();
    expect(a.take(2 + windowSec)).toEqual({ shift: { dxPx: 0, dyPx: 20 }, from: 0 });
    expect(a.active).toBe(false); // corrected: nothing more is collected
    expect(a.take(100)).toBeNull();
  });

  it('waits past the window until there are enough throws', () => {
    const a = new AutoCorrector();
    a.arm();
    a.add(runPeak(400, 320, 0));
    expect(a.take(20)).toBeNull();
    throws(a, 21);
    expect(a.take(26)).not.toBeNull();
  });

  it('moves targets that are off to one side of every throw, once there are enough', () => {
    const a = new AutoCorrector();
    a.arm();
    for (let i = 0; i < 7; i++) a.add(runPeak(i % 2 === 0 ? 300 : 500, 320, i));
    expect(a.take(7)).toBeNull();
    a.add(runPeak(500, 320, 7));
    const due = a.take(7.1);
    expect(due).toEqual({ shift: { dxPx: -200, dyPx: 20 }, from: 0 });
    if (due === null) return;
    const { after } = a.apply(due);
    expect(new Set(after.map((p) => p.result?.side))).toEqual(new Set(['left', 'right']));
  });

  it('does not correct again after a drop: once per run', () => {
    const a = new AutoCorrector();
    a.arm();
    throws(a, 0);
    const first = a.take(windowSec);
    expect(first).not.toBeNull();
    if (first === null) return;
    a.apply(first);
    expect(a.active).toBe(false); // nothing more to collect
    a.checkDrop(1.5 + dropSec + peakLagSec);
    a.add(runPeak(400, 280, 40)); // ignored once corrected
    throws(a, 40, -30);
    keepThrowing(a, 42, 45, -30);
    expect(a.take(40 + windowSec)).toBeNull();
    expect(a.take(100)).toBeNull();
  });

  it('starts the first window over after a drop before it was taken', () => {
    const a = new AutoCorrector();
    a.arm();
    throws(a, 0);
    a.checkDrop(1.5 + dropSec + peakLagSec);
    expect(a.take(20)).toBeNull();
    throws(a, 20);
    keepThrowing(a, 22, 25);
    expect(a.take(25)?.from).toBe(4);
  });

  it('does not count low peaks as throws', () => {
    const a = new AutoCorrector();
    a.arm();
    throws(a, 0);
    a.add(runPeak(400, 900, 3));
    a.checkDrop(1.5 + dropSec + peakLagSec);
    expect(a.take(20)).toBeNull(); // the drop started the measurement over
  });

  it('does nothing unless armed, and clear forgets the throws', () => {
    const a = new AutoCorrector();
    throws(a, 0);
    expect(a.take(10)).toBeNull();
    a.arm();
    throws(a, 0);
    a.clear();
    expect(a.take(10)).toBeNull();
    a.checkDrop(10);
    expect(a.active).toBe(true);
    throws(a, 10);
    a.disarm();
    a.checkDrop(30);
    expect(a.take(30)).toBeNull();
  });
});

describe('rebuildRun keeps the metronome data', () => {
  it('keeps each throw’s tempo class and arcade bonus, so a rescore does not lose them', () => {
    const peaks: RunPeak[] = [
      { ...runPeak(400, 300, 1), tempo: 'onTempo', bonus: 100 },
      { ...runPeak(800, 300, 2), tempo: 'fast' },
      { ...runPeak(400, 300, 3), tempo: 'slow' },
    ];
    const after = rescore(peaks, { dxPx: 0, dyPx: 10 });
    const { stats } = rebuildRun(after, new RoundTimeline());
    expect(stats).toMatchObject({ onTempo: 1, fast: 1, slow: 1, bonusPoints: 100 });
  });
});
