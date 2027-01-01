import { describe, expect, it } from 'vitest';
import { formatTimeSec } from './format';

describe('formatTimeSec', () => {
  it('formats zero', () => {
    expect(formatTimeSec(0)).toBe('0:00.000');
  });

  it('formats minutes, seconds and milliseconds', () => {
    expect(formatTimeSec(75.5)).toBe('1:15.500');
    expect(formatTimeSec(3599.999)).toBe('59:59.999');
  });

  it('rounds to the nearest millisecond without producing 60 seconds', () => {
    expect(formatTimeSec(59.9996)).toBe('1:00.000');
  });

  it('treats NaN, Infinity and negatives as zero', () => {
    expect(formatTimeSec(Number.NaN)).toBe('0:00.000');
    expect(formatTimeSec(Number.POSITIVE_INFINITY)).toBe('0:00.000');
    expect(formatTimeSec(-3)).toBe('0:00.000');
  });
});
