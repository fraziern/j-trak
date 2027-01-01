import { describe, expect, it } from 'vitest';
import { ballColorNames } from '../detect/ballClasses';
import { detectionColor, drawDetections } from './detectionOverlay';

const coco = { id: 'yolo26n-320', inputSizePx: 320, classes: 'coco' } as const;
const ball = { id: 'ball-416', inputSizePx: 416, classes: 'ballColors' } as const;

describe('detectionColor', () => {
  it('draws a ball model box in the color it names', () => {
    expect([0, 1, 2, 3].map((id) => detectionColor(ball, id))).toEqual([
      '#ff4d4d',
      '#4dff6a',
      '#4da3ff',
      '#ffffff',
    ]);
  });

  it('gives every class of the shared list its own box color', () => {
    const colors = ballColorNames.map((_, id) => detectionColor(ball, id));
    expect(colors).not.toContain('#39ff14'); // the generic fallback means a class has no entry
    expect(new Set(colors).size).toBe(ballColorNames.length);
  });

  it('draws COCO balls green and other classes amber', () => {
    expect(detectionColor(coco, 32)).toBe('#39ff14');
    expect(detectionColor(coco, 0)).toBe('#ffb020');
    expect(detectionColor(ball, 7)).toBe('#ffb020');
    expect(detectionColor(null, 32)).toBe('#ffb020');
  });
});

describe('drawDetections', () => {
  it('draws boxes outside the tracking zone faintly and restores the opacity', () => {
    const alphas: number[] = [];
    const fake = {
      globalAlpha: 1,
      strokeRect: (): void => {
        alphas.push(fake.globalAlpha);
      },
    };
    const ctx = fake as unknown as CanvasRenderingContext2D;
    const view = { widthPx: 1280, heightPx: 720 } as Parameters<typeof drawDetections>[1];
    const at = (x: number) => ({
      box: { x1: x, y1: 10, x2: x + 10, y2: 20 },
      score: 1,
      classId: 0,
    });
    const zone = { x1: 0, y1: 0, x2: 100, y2: 100 };
    drawDetections(ctx, view, [at(500), at(50)], ball, zone);
    expect(alphas).toEqual([0.25, 1]);
    expect(ctx.globalAlpha).toBe(1);
    alphas.length = 0;
    drawDetections(ctx, view, [at(500)], ball);
    expect(alphas).toEqual([1]);
  });
});
