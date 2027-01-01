import { describe, expect, it } from 'vitest';
import { ballColors } from './ballColors';
import { ballIds } from './labels';

describe('ballColors', () => {
  it('has a color for every ball id, and no others', () => {
    expect(Object.keys(ballColors).sort()).toEqual([...ballIds].sort());
  });

  it('gives every ball its own color', () => {
    expect(new Set(Object.values(ballColors)).size).toBe(ballIds.length);
  });
});
