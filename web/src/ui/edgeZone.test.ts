import { describe, expect, it } from 'vitest';
import { nearEdges } from './edgeZone';

describe('nearEdges', () => {
  it('is in neither strip in the middle of the window', () => {
    expect(nearEdges(960, 540, 1920, 1080, 32)).toEqual({ left: false, bottom: false });
  });

  it('is in the left strip within the zone of the left edge', () => {
    expect(nearEdges(0, 540, 1920, 1080, 32).left).toBe(true);
    expect(nearEdges(32, 540, 1920, 1080, 32).left).toBe(true);
    expect(nearEdges(33, 540, 1920, 1080, 32).left).toBe(false);
  });

  it('is in the bottom strip within the zone of the bottom edge', () => {
    expect(nearEdges(960, 1079, 1920, 1080, 32).bottom).toBe(true);
    expect(nearEdges(960, 1048, 1920, 1080, 32).bottom).toBe(true);
    expect(nearEdges(960, 1047, 1920, 1080, 32).bottom).toBe(false);
  });

  it('the bottom-left corner is in both, the right edge and the top in neither', () => {
    expect(nearEdges(5, 1075, 1920, 1080, 32)).toEqual({ left: true, bottom: true });
    expect(nearEdges(1915, 5, 1920, 1080, 32)).toEqual({ left: false, bottom: false });
  });
});
