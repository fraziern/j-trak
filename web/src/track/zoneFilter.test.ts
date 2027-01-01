import { describe, expect, it } from 'vitest';
import { detectionsInZone, inZone } from './zoneFilter';

const box = { x1: 100, y1: 200, x2: 300, y2: 300 };

describe('zone filter', () => {
  it('includes its edges and excludes what is beyond them', () => {
    expect(inZone(box, 100, 200)).toBe(true);
    expect(inZone(box, 300, 300)).toBe(true);
    expect(inZone(box, 99, 250)).toBe(false);
    expect(inZone(box, 200, 301)).toBe(false);
  });

  it('keeps detections by their box center, and everything without a zone', () => {
    const inside = { box: { x1: 80, y1: 240, x2: 130, y2: 260 } }; // center x 105
    const outside = { box: { x1: 60, y1: 240, x2: 110, y2: 260 } }; // center x 85
    expect(detectionsInZone(box, [inside, outside])).toEqual([inside]);
    expect(detectionsInZone(null, [inside, outside])).toEqual([inside, outside]);
  });
});
