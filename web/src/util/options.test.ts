import { describe, expect, it } from 'vitest';
import { requireNumber, requireNumbers, withDefaults } from './options';

describe('withDefaults', () => {
  const defaults = { gatePx: 60, gate: true };

  it('puts the given options over the defaults and leaves the defaults alone', () => {
    expect(withDefaults(defaults, { gatePx: 10 })).toEqual({ gatePx: 10, gate: true });
    expect(defaults).toEqual({ gatePx: 60, gate: true });
  });

  it('keeps 0 and false, but not null or undefined', () => {
    expect(withDefaults(defaults, { gatePx: 0, gate: false })).toEqual({ gatePx: 0, gate: false });
    const loose = { gatePx: null, gate: undefined } as unknown as Partial<typeof defaults>;
    expect(withDefaults(defaults, loose)).toEqual(defaults);
  });

  it('leaves out options that have no default', () => {
    const extra = { gatePx: 1, other: 2 };
    expect(withDefaults(defaults, extra)).toEqual({ gatePx: 1, gate: true });
  });
});

describe('requireNumber(s)', () => {
  it('rejects negative, NaN and infinite values, and zero unless allowed', () => {
    for (const bad of [-1, Number.NaN, Number.POSITIVE_INFINITY, 0])
      expect(() => requireNumber('aPx', bad)).toThrow(RangeError);
    expect(requireNumber('aPx', 0, true)).toBe(0);
    expect(requireNumber('aPx', 3)).toBe(3);
  });

  it('names the option that is out of range', () => {
    expect(() => {
      requireNumbers({ aPx: 1, bPx: -2 }, ['aPx', 'bPx']);
    }).toThrow('bPx must be positive: -2');
  });
});
