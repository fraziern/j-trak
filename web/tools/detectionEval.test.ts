import { describe, expect, it } from 'vitest';
import { evaluateDetections, iou } from './detectionEval';

const label = (ball: string, x: number) => ({ ball, x1: x, y1: 0, x2: x + 100, y2: 100 });

describe('iou', () => {
  it('is 1 for the same box, 0 for apart, and partial otherwise', () => {
    expect(iou([0, 0, 10, 10], [0, 0, 10, 10])).toBe(1);
    expect(iou([0, 0, 10, 10], [20, 0, 30, 10])).toBe(0);
    expect(iou([0, 0, 10, 10], [5, 0, 15, 10])).toBeCloseTo(1 / 3);
  });
});

describe('evaluateDetections', () => {
  const labels = [
    { tSec: 1, boxes: [label('red', 0), label('green', 300)] },
    { tSec: 2, boxes: [label('red', 0)] },
  ];
  it('counts found balls, false boxes, color and frames with no detector result', () => {
    const r = evaluateDetections(
      labels,
      [
        {
          tSec: 1.001,
          boxes: [
            [2, 0, 102, 100, 0.9],
            [600, 0, 700, 100, 0.8],
          ],
          cls: [0, 0],
        },
      ],
      0.01,
    );
    expect(r.labeledFrames).toBe(2);
    expect(r.detectedFrames).toBe(1);
    expect(r.labeledBalls).toBe(3);
    expect(r.labeledBallsOnDetectedFrames).toBe(2);
    expect(r.matched).toBe(1);
    expect(r.boxes).toBe(2);
    expect(r.falseBoxes).toEqual([{ tSec: 1, xPx: 650, yPx: 50 }]);
    expect(r.missed).toEqual([{ tSec: 1, ball: 'green' }]);
    expect(r.colored).toBe(1);
    expect(r.colorRight).toBe(1);
    expect(r.medianCenterErrorPx).toBe(2);
  });
  it('does not match one box to two labels', () => {
    const r = evaluateDetections(
      [{ tSec: 1, boxes: [label('red', 0), label('blue', 5)] }],
      [{ tSec: 1, boxes: [[0, 0, 100, 100, 1]] }],
      0.01,
    );
    expect(r.matched).toBe(1);
    expect(r.missed).toHaveLength(1);
  });
});
