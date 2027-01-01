import { describe, expect, it } from 'vitest';
import {
  BallColorCounter,
  BallCountWatch,
  ballCountText,
  defaultBallCount,
  isBallCount,
  mismatchSec,
  parseBallCount,
} from './ballCount';

describe('parseBallCount', () => {
  it('takes 3, 4 and 5 as numbers or menu text', () => {
    expect(parseBallCount(4)).toBe(4);
    expect(parseBallCount('5')).toBe(5);
    expect(parseBallCount(' 3 ')).toBe(3);
  });
  it('gives the default for anything else', () => {
    for (const bad of [2, 6, 3.5, '', 'four', null, undefined, NaN, {}]) {
      expect(parseBallCount(bad)).toBe(defaultBallCount);
    }
    expect(isBallCount(4)).toBe(true);
    expect(isBallCount('4')).toBe(false);
  });
});

describe('BallCountWatch', () => {
  it('reports a mismatch only after it has lasted', () => {
    const w = new BallCountWatch();
    expect(w.update(0, 4, 5, true)).toBeNull();
    expect(w.update(mismatchSec - 0.1, 4, 5, true)).toBeNull();
    expect(w.update(mismatchSec, 4, 5, true)).toBe(-1);
    expect(w.update(mismatchSec + 3, 6, 5, true)).toBe(1);
  });

  it('starts over when the count matches or nothing is moving', () => {
    const w = new BallCountWatch();
    w.update(0, 4, 5, true);
    expect(w.update(1, 5, 5, true)).toBeNull(); // matched: the clock restarts
    expect(w.update(1.5, 4, 5, true)).toBeNull();
    expect(w.update(3, 4, 5, true)).toBeNull(); // 1.5 s since the new mismatch
    expect(w.update(3.6, 4, 5, true)).toBe(-1);
    expect(w.update(4, 0, 5, false)).toBeNull(); // not juggling: no report
    expect(w.update(4.5, 4, 5, true)).toBeNull(); // and the clock restarted
  });

  it('starts over when the clip seeks or loops back', () => {
    const w = new BallCountWatch();
    w.update(10, 4, 5, true);
    expect(w.update(12, 4, 5, true)).toBe(-1);
    expect(w.update(1, 4, 5, true)).toBeNull(); // jumped back to 1 s
    expect(w.update(1 + mismatchSec, 4, 5, true)).toBe(-1);
  });

  it('reset clears a running mismatch', () => {
    const w = new BallCountWatch();
    w.update(0, 3, 5, true);
    w.reset();
    expect(w.update(mismatchSec, 3, 5, true)).toBeNull();
  });
});

describe('ballCountText', () => {
  it('says missing and extra balls', () => {
    expect(ballCountText(5, 5)).toBe('5 of 5 balls');
    expect(ballCountText(4, 5)).toBe('4 of 5 balls (1 missing)');
    expect(ballCountText(2, 5)).toBe('2 of 5 balls (3 missing)');
    expect(ballCountText(4, 3)).toBe('4 of 3 balls (1 extra)');
  });
});

describe('BallColorCounter', () => {
  const frames = (counter: BallColorCounter, colors: number[], n: number): void => {
    for (let i = 0; i < n; i++) counter.observe(colors);
  };

  it('is the color count seen on most frames', () => {
    const c = new BallColorCounter();
    frames(c, [0, 1, 2, 4], 100);
    frames(c, [0, 1, 2], 20); // a ball lost for a moment
    frames(c, [0, 1, 2, 4, 5, 6], 5); // a stray color
    expect(c.detected(3)).toBe(4);
  });

  it('counts a color once however many tracks have it', () => {
    const c = new BallColorCounter();
    frames(c, [0, 0, 1, 2], 60);
    expect(c.detected(5)).toBe(3);
  });

  it('keeps to 3 to 5', () => {
    const c = new BallColorCounter();
    frames(c, [0, 1, 2, 4, 5, 6], 60);
    expect(c.detected(3)).toBe(5);
  });

  it('uses the fallback with too few frames, too few colors, or nothing seen', () => {
    const few = new BallColorCounter();
    frames(few, [0, 1, 2, 4], 5);
    expect(few.detected(3)).toBe(3);
    const two = new BallColorCounter();
    frames(two, [0, 1], 100);
    expect(two.detected(4)).toBe(4);
    expect(new BallColorCounter().detected(5)).toBe(5);
  });

  it('starts again after a reset', () => {
    const c = new BallColorCounter();
    frames(c, [0, 1, 2, 4], 60);
    c.reset();
    expect(c.detected(3)).toBe(3);
  });
});
