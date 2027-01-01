import { describe, expect, it } from 'vitest';
import {
  accuracyOf,
  addRecord,
  historyVersion,
  maxRecords,
  parseHistory,
  serializeHistory,
  summarizeHistory,
  trendWindow,
  type RoundRecord,
  editRound,
  parsePattern,
  patternsOf,
} from './history';

const round = (over: Partial<RoundRecord> = {}): RoundRecord => ({
  endedAtMs: 1_700_000_000_000,
  durationSec: 60,
  plannedSec: 60,
  points: 100,
  hits: 8,
  throws: 10,
  bestStreak: 4,
  ...over,
});

describe('parseHistory / serializeHistory', () => {
  it('round-trips the records in order', () => {
    const list = [round({ points: 1 }), round({ points: 2 })];
    expect(parseHistory(serializeHistory(list))).toEqual(list);
  });

  it('gives an empty history for missing, unreadable or another-version text', () => {
    expect(parseHistory(null)).toEqual([]);
    expect(parseHistory('not json')).toEqual([]);
    expect(parseHistory('[]')).toEqual([]);
    expect(
      parseHistory(JSON.stringify({ version: historyVersion + 1, records: [round()] })),
    ).toEqual([]);
    expect(parseHistory(JSON.stringify({ version: historyVersion, records: 5 }))).toEqual([]);
  });

  it('still loads a record saved with a difficulty (removed in 6.10)', () => {
    const text = JSON.stringify({
      version: historyVersion,
      records: [{ ...round({ points: 7 }), difficulty: 'hard' }],
    });
    expect(parseHistory(text).map((r) => r.points)).toEqual([7]);
  });

  it('skips bad records and keeps the good ones', () => {
    const text = JSON.stringify({
      version: historyVersion,
      records: [
        round({ points: 1 }),
        { ...round(), points: 'lots' },
        { ...round(), hits: 11 }, // more hits than throws
        { ...round(), throws: -1 },
        null,
        round({ points: 2 }),
      ],
    });
    expect(parseHistory(text).map((r) => r.points)).toEqual([1, 2]);
  });

  it('round-trips a round’s analysis, with null where it could not be worked out', () => {
    const analysis = {
      spreadTargetRadii: 0.8,
      spreadOwnRadii: 0.5,
      heightSdRadii: 0.4,
      widthSdRadii: 0.3,
      drops: 2,
      dropsPerMin: 1.5,
      longestRun: 30,
      meanRun: 20,
      bpm: 150,
      bpmSdPct: 12,
      activeFrac: 0.9,
      accuracyChange: null,
      spreadChange: -0.1,
    };
    const back = parseHistory(serializeHistory([round({ analysis })]));
    expect(back[0]?.analysis).toEqual(analysis);
  });

  it('round-trips the ball count and ignores a bad one', () => {
    expect(parseHistory(serializeHistory([round({ balls: 4 })]))[0]?.balls).toBe(4);
    const bad = JSON.stringify({
      version: historyVersion,
      records: [
        { ...round(), balls: 'four' },
        { ...round(), balls: 2.5 },
      ],
    });
    expect(parseHistory(bad).map((x) => x.balls)).toEqual([undefined, undefined]);
  });

  it('drops an analysis with a negative or fractional-bad count', () => {
    const analysis = {
      spreadTargetRadii: null,
      spreadOwnRadii: null,
      heightSdRadii: null,
      widthSdRadii: null,
      drops: -1,
      dropsPerMin: null,
      longestRun: 3,
      meanRun: null,
      bpm: null,
      bpmSdPct: null,
      activeFrac: null,
      accuracyChange: null,
      spreadChange: null,
    };
    const back = parseHistory(serializeHistory([round({ analysis })]));
    expect(back).toHaveLength(1);
    expect(back[0]?.analysis).toBeUndefined();
  });

  it('drops a malformed analysis but keeps the round', () => {
    const text = JSON.stringify({
      version: historyVersion,
      records: [{ ...round({ points: 3 }), analysis: { drops: 'many', longestRun: 4 } }],
    });
    const back = parseHistory(text);
    expect(back.map((r) => r.points)).toEqual([3]);
    expect(back[0]?.analysis).toBeUndefined();
  });

  it('keeps which app played a round and ignores anything else', () => {
    const list = [round({ app: 'android' }), round({ app: 'web' })];
    expect(parseHistory(serializeHistory(list))).toEqual(list);
    const text = JSON.stringify({ version: historyVersion, records: [{ ...round(), app: 'ios' }] });
    expect(parseHistory(text)[0]).toEqual(round());
  });

  it('keeps only the newest records', () => {
    const many = Array.from({ length: maxRecords + 5 }, (_, i) => round({ points: i }));
    const back = parseHistory(serializeHistory(many));
    expect(back).toHaveLength(maxRecords);
    expect(back[0]?.points).toBe(5);
  });
});

describe("the Android app's steadiness", () => {
  it('passes through, and a bad one is dropped', () => {
    const steadiness = { spreadCm: null, stops: 1, nonstopSec: 26.2, nonstopMultiplier: 4 };
    const list = [round({ app: 'android', steadiness })];
    expect(parseHistory(serializeHistory(list))).toEqual(list);
    const bad = serializeHistory(list).replace('"stops":1', '"stops":"x"');
    expect(parseHistory(bad)[0]).toEqual(round({ app: 'android' }));
  });
});

describe('addRecord', () => {
  it('appends without changing the input, and drops the oldest past the limit', () => {
    const list = Array.from({ length: maxRecords }, (_, i) => round({ points: i }));
    const next = addRecord(list, round({ points: 999 }));
    expect(list).toHaveLength(maxRecords);
    expect(next).toHaveLength(maxRecords);
    expect(next[0]?.points).toBe(1);
    expect(next.at(-1)?.points).toBe(999);
  });
});

describe('accuracyOf', () => {
  it('is hits over throws, or null with no throws', () => {
    expect(accuracyOf(round({ hits: 3, throws: 4 }))).toBe(0.75);
    expect(accuracyOf(round({ hits: 0, throws: 0 }))).toBeNull();
  });
});

describe('summarizeHistory', () => {
  it('is null for no rounds', () => {
    expect(summarizeHistory([])).toBeNull();
  });

  it('gives the best, means and no trend until there are enough rounds', () => {
    const s = summarizeHistory([round({ points: 50 }), round({ points: 150, hits: 5 })]);
    expect(s).toMatchObject({ rounds: 2, bestPoints: 150, meanPoints: 100, pointsTrend: null });
    expect(s?.meanAccuracy).toBeCloseTo(0.65);
  });

  it('compares the newest rounds with the ones before them', () => {
    const before = Array.from({ length: trendWindow }, () => round({ points: 100 }));
    const recent = Array.from({ length: trendWindow }, () => round({ points: 130 }));
    const s = summarizeHistory([...before, ...recent]);
    expect(s?.recentPoints).toBe(130);
    expect(s?.pointsTrend).toBe(30);
  });

  it('ignores rounds without throws in the accuracy mean', () => {
    const s = summarizeHistory([round({ hits: 0, throws: 0, points: 0 }), round()]);
    expect(s?.meanAccuracy).toBeCloseTo(0.8);
  });
});

describe('metronome rounds', () => {
  it('keeps the metronome fields and parses old records without them', () => {
    const base = {
      endedAtMs: 1,
      durationSec: 60,
      plannedSec: 60,
      points: 100,
      hits: 5,
      throws: 6,
      bestStreak: 3,
    };
    const withM = { ...base, metronome: { bpm: 120, onTempo: 3, fast: 1, slow: 0 } };
    const parsed = parseHistory(serializeHistory([base, withM]));
    expect(parsed[0]?.metronome).toBeUndefined();
    expect(parsed[1]?.metronome).toEqual({ bpm: 120, onTempo: 3, fast: 1, slow: 0 });
  });
});

describe('pattern names', () => {
  it('trims, joins spaces, limits the length and takes anything else as none', () => {
    expect(parsePattern('  552 ')).toBe('552');
    expect(parsePattern('Mills   Mess')).toBe('Mills Mess');
    expect(parsePattern('x'.repeat(40))).toHaveLength(24);
    expect(parsePattern(552)).toBe('');
    expect(parsePattern(undefined)).toBe('');
  });

  it('is kept by a saved round only when not empty', () => {
    const read = (pattern: unknown) =>
      parseHistory(JSON.stringify({ version: 1, records: [{ ...round(), pattern }] }))[0];
    expect(read('552')?.pattern).toBe('552');
    expect(read('  ')).not.toHaveProperty('pattern');
    expect(read(7)).not.toHaveProperty('pattern');
  });

  it('lists each pattern once, numbers in numeric order', () => {
    const list = ['744', '51', '744'].map((pattern) => ({ ...round(), pattern }));
    expect(patternsOf([...list, round()])).toEqual(['51', '744']);
  });
});

describe('editRound', () => {
  it('changes only the ball count and pattern', () => {
    const before = { ...round(), balls: 3 };
    const after = editRound(before, { balls: 4, pattern: ' 552 ' });
    expect(after).toEqual({ ...before, balls: 4, pattern: '552' });
    expect(before.balls).toBe(3);
  });

  it('removes what is left empty', () => {
    const after = editRound(
      { ...round(), balls: 4, pattern: '552' },
      { balls: undefined, pattern: ' ' },
    );
    expect(after).toEqual(round());
  });
});
