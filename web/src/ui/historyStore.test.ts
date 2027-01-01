import { describe, expect, it } from 'vitest';
import type { RoundRecord } from '../game/history';
import { clearLegacyHistory, historyKey, loadHistory, saveHistory } from './historyStore';

const round: RoundRecord = {
  endedAtMs: 1_700_000_000_000,
  durationSec: 60,
  plannedSec: 60,
  points: 90,
  hits: 7,
  throws: 9,
  bestStreak: 3,
};

describe('historyStore', () => {
  it('saves and loads rounds through the storage', () => {
    const data = new Map<string, string>();
    const storage = {
      getItem: (k: string) => data.get(k) ?? null,
      setItem: (k: string, v: string) => void data.set(k, v),
    };
    saveHistory([round], storage);
    expect(data.has(historyKey)).toBe(true);
    expect(loadHistory(storage)).toEqual([round]);
  });

  it('loads an empty history for missing storage, bad text or a storage that throws', () => {
    expect(loadHistory(null)).toEqual([]);
    expect(loadHistory({ getItem: () => '{oops' })).toEqual([]);
    expect(
      loadHistory({
        getItem: () => {
          throw new Error('blocked');
        },
      }),
    ).toEqual([]);
  });

  it('removes the old copy, and ignores a storage that refuses', () => {
    const removed: string[] = [];
    clearLegacyHistory({ removeItem: (key) => removed.push(key) });
    expect(removed).toEqual([historyKey]);
    expect(() => {
      clearLegacyHistory({
        removeItem: () => {
          throw new Error('blocked');
        },
      });
      clearLegacyHistory(null);
    }).not.toThrow();
  });

  it('ignores a full or blocked storage when saving', () => {
    expect(() => {
      saveHistory([round], {
        setItem: () => {
          throw new Error('quota');
        },
      });
      saveHistory([round], null);
    }).not.toThrow();
  });
});
