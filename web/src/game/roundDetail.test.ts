import { describe, expect, it } from 'vitest';
import { exportVersion, parseDetail, parseExport, serializeExport } from './roundDetail';
import { sampleDetail, sampleRecord } from './testRounds';

describe('parseDetail', () => {
  it('accepts a detail as stored', () => {
    const detail = sampleDetail();
    expect(parseDetail(JSON.parse(JSON.stringify(detail)))).toEqual(detail);
  });

  it('rejects what the dashboard could not draw', () => {
    expect(parseDetail(null)).toBeNull();
    expect(parseDetail({ ...sampleDetail(), throws: 'many' })).toBeNull();
    expect(parseDetail({ ...sampleDetail(), mode: 'both' })).toBeNull();
    expect(parseDetail({ ...sampleDetail(), frame: { widthPx: 'x', heightPx: 1 } })).toBeNull();
    expect(parseDetail({ ...sampleDetail(), throws: [{ tSec: 1 }] })).toBeNull();
    expect(parseDetail({ ...sampleDetail(), arcs: [{ points: [] }] })).toBeNull();
    expect(parseDetail({ ...sampleDetail(), targets: { left: {}, right: {} } })).toBeNull();
  });

  it('rejects a summary or frame the dashboard would choke on', () => {
    const d = sampleDetail();
    expect(parseDetail({ ...d, summary: { ...d.summary, meanScore: undefined } })).toBeNull();
    expect(parseDetail({ ...d, summary: { ...d.summary, left: { scored: 1 } } })).toBeNull();
    expect(parseDetail({ ...d, frame: { widthPx: 0, heightPx: 480 } })).toBeNull();
    expect(
      parseDetail({ ...d, targets: { ...d.targets, left: { xPx: 1, yPx: 1, radiusPx: 0 } } }),
    ).toBeNull();
    expect(parseDetail({ ...d, stillUrl: 'javascript:alert(1)' })).toBeNull();
    expect(parseDetail({ ...d, stillUrl: 'data:image/jpeg;base64,AAAA' })).not.toBeNull();
  });

  it('accepts no targets and no still', () => {
    expect(parseDetail({ ...sampleDetail(), targets: null, stillUrl: null })).not.toBeNull();
  });
});

describe('export file', () => {
  it('round-trips rounds with and without a detail', () => {
    const rounds = [
      { record: sampleRecord(1), detail: sampleDetail() },
      { record: sampleRecord(2), detail: null },
    ];
    expect(parseExport(serializeExport(rounds))).toEqual(rounds);
  });

  it('gives nothing for unreadable text or another version', () => {
    expect(parseExport('nope')).toEqual([]);
    expect(parseExport(JSON.stringify({ version: exportVersion + 1, rounds: [] }))).toEqual([]);
    expect(parseExport(JSON.stringify({ version: exportVersion, rounds: 3 }))).toEqual([]);
  });

  it('skips a bad round, and keeps a good record whose detail is bad', () => {
    const text = JSON.stringify({
      version: exportVersion,
      rounds: [
        { record: { points: 'x' }, detail: null },
        { record: sampleRecord(5), detail: { throws: 5 } },
        7,
      ],
    });
    const back = parseExport(text);
    expect(back).toHaveLength(1);
    expect(back[0]?.record.endedAtMs).toBe(5);
    expect(back[0]?.detail).toBeNull();
  });
});
