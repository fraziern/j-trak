import { describe, expect, it } from 'vitest';
import { dropPeriods, dropSec } from './drop';

describe('dropPeriods', () => {
  it('is each gap of the drop length or more, and a quiet end', () => {
    expect(dropPeriods([8, 5, 5.5, 8 + dropSec - 0.1], 20)).toEqual([
      { fromSec: 5.5, toSec: 8 },
      { fromSec: 8 + dropSec - 0.1, toSec: 20 },
    ]);
  });

  it('counts a gap of exactly the drop length', () => {
    expect(dropPeriods([1, 1 + dropSec], 1 + dropSec)).toEqual([
      { fromSec: 1, toSec: 1 + dropSec },
    ]);
  });

  it('leaves out the wait before the first throw, and has none without throws', () => {
    expect(dropPeriods([10, 10.5], 11)).toEqual([]);
    expect(dropPeriods([], 30)).toEqual([]);
  });
});
