import { describe, expect, it } from 'vitest';
import { ballCountOfClip, checkLabels, labelCheckLines } from './labelCheck';

const frame = (tSec: number, ...balls: string[]) => ({
  tSec,
  boxes: balls.map((ball) => ({ ball })),
});

describe('ballCountOfClip', () => {
  it('reads the count from the name, else the fallback', () => {
    expect(ballCountOfClip('20261207_M1_plain_4b_01.mp4')).toBe(4);
    expect(ballCountOfClip('20261207_M1_plain_4b_552_02.mp4')).toBe(4); // a pattern tag after it
    expect(ballCountOfClip('20261208_M2_lights-on_5b_02.mp4')).toBe(5);
    expect(ballCountOfClip('20261130_A1_lights-on_01.mp4')).toBe(3);
    expect(ballCountOfClip('20261130_A1_lights-on_01.mp4', 4)).toBe(4);
    expect(ballCountOfClip('x_0b_y.mp4')).toBe(3);
  });
});

describe('checkLabels', () => {
  it('is clean when every box has a color and no frame has too many', () => {
    const c = checkLabels([frame(1, 'red', 'green', 'blue', 'purple'), frame(2, 'red')], 4);
    expect(c).toMatchObject({ unknownBoxes: 0, unknownFramesSec: [], overFrames: [] });
    expect(labelCheckLines(c)).toEqual([
      'label check: ok, no unknown boxes and no frame with more than 4 boxes (2 frames)',
    ]);
  });

  it('reports unknown boxes and frames over the ball count', () => {
    const c = checkLabels(
      [
        frame(6.46, 'purple', 'red', 'unknown'),
        frame(9.33, 'red', 'blue', 'green', 'purple', 'unknown'),
        frame(10, 'red'),
      ],
      4,
    );
    expect(c.unknownBoxes).toBe(2);
    expect(c.unknownFramesSec).toEqual([6.46, 9.33]);
    expect(c.overFrames).toEqual([{ tSec: 9.33, boxes: 5 }]);
    expect(labelCheckLines(c)).toEqual([
      'label check: 2 unknown box(es) in 2 frame(s), at 6.46 s, 9.33 s',
      'label check: 1 frame(s) with more than 4 boxes, at 9.33 s (5)',
    ]);
  });

  it('shortens a long list of times', () => {
    const frames = Array.from({ length: 12 }, (_, i) => frame(i, 'unknown'));
    const [line] = labelCheckLines(checkLabels(frames, 4));
    expect(line).toContain('12 unknown box(es) in 12 frame(s)');
    expect(line?.endsWith(', ...')).toBe(true);
  });
});
