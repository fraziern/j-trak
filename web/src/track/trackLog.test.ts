import { describe, expect, it } from 'vitest';
import { applyZone, TrackLog } from './trackLog';
import { TrackManager } from './trackManager';

const meta = { clip: 'clip.mp4', widthPx: 1920, heightPx: 1080, options: {} };

describe('TrackLog', () => {
  it('records frames, detections and blobs with rounded numbers', () => {
    const log = new TrackLog();
    log.detections(1.23456, 1.2, [{ x1: 10.4, y1: 20.6, x2: 50.2, y2: 60.9, score: 0.8765 }]);
    log.blob(1.3, 1.25, 4, { xPx: 100.4, yPx: 200.5, pixels: 321 });
    log.blob(1.3, 1.25, 5, null);
    const out = log.toJSON(meta);
    expect(out.records[0]).toEqual({ k: 'd', now: 1.235, t: 1.2, boxes: [[10, 21, 50, 61, 0.88]] });
    expect(out.records[1]).toEqual({ k: 'b', now: 1.3, t: 1.25, id: 4, x: 100, y: 201, px: 321 });
    expect(out.records[2]).toEqual({
      k: 'b',
      now: 1.3,
      t: 1.25,
      id: 5,
      x: null,
      y: null,
      px: null,
    });
  });

  it('records the model class of each box, only when every box has one', () => {
    const log = new TrackLog();
    const box = { x1: 0, y1: 0, x2: 10, y2: 10, score: 0.9 };
    log.detections(1, 1, [
      { ...box, classId: 2 },
      { ...box, classId: 0 },
    ]);
    log.detections(2, 2, [{ ...box, classId: 1 }, box]);
    log.detections(3, 3, []);
    const records = log.toJSON(meta).records;
    expect(records[0]).toMatchObject({ cls: [2, 0] });
    expect(records[1]).not.toHaveProperty('cls');
    expect(records[2]).not.toHaveProperty('cls');
  });

  it('records a peak with its outcome, and the target it was scored against', () => {
    const log = new TrackLog();
    const peak = {
      trackId: 3,
      classId: 1,
      tSec: 4.12345,
      xPx: 700.44,
      yPx: 210.06,
      detectedSec: 4.1349,
      rmsPx: 1.234,
      samples: 20,
    };
    log.peak(peak, 'hit', { xPx: 690, yPx: 200, radiusPx: 40.04, distPx: 14.5 });
    log.peak(peak, 'low');
    const [hit, low] = log.toJSON(meta).records;
    expect(hit).toEqual({
      k: 'p',
      t: 4.123,
      det: 4.135,
      id: 3,
      cls: 1,
      x: 700.4,
      y: 210.1,
      rms: 1.2,
      res: 'hit',
      tx: 690,
      ty: 200,
      r: 40,
      d: 14.5,
    });
    expect(low).toMatchObject({ k: 'p', res: 'low' });
    expect(low).not.toHaveProperty('tx');
  });

  it('keeps only the most recent records', () => {
    const log = new TrackLog(100);
    for (let i = 0; i < 250; i++) log.note(i, 'x');
    expect(log.length).toBeLessThanOrEqual(100);
    const last = log.toJSON(meta).records.at(-1);
    expect(last).toEqual({ k: 'n', t: 249, what: 'x' });
  });

  it('survives JSON round trip with tracker events and frames from a real tracker', () => {
    const log = new TrackLog();
    const m = new TrackManager({
      filter: { gPxPerS2: 0 },
      onEvent: (e) => {
        log.event(e);
      },
    });
    const det = (x: number, y: number) => ({
      box: { x1: x - 20, y1: y - 20, x2: x + 20, y2: y + 20 },
      score: 0.9,
      classId: 0,
    });
    for (let i = 0; i < 8; i++) {
      m.advance(i / 60);
      m.ingest(i / 60, [det(100, 300)]);
      log.frame(i / 60, m.tracks);
    }
    m.advance(8 / 60);
    m.ingest(8 / 60, [det(180, 300)]); // a far detection: the filter restarts
    const text = JSON.stringify(log.toJSON(meta));
    const back = JSON.parse(text) as ReturnType<TrackLog['toJSON']>;
    const kinds = back.records.map((r) => (r.k === 'e' ? `e:${String(r.kind)}` : r.k));
    expect(kinds).toContain('e:birth');
    expect(kinds).toContain('e:restart');
    expect(kinds.filter((k) => k === 'f')).toHaveLength(8);
    const restart = back.records.find((r) => r.k === 'e' && r.kind === 'restart');
    expect(restart).toMatchObject({ cause: 'detection' });
    expect(Number((restart as Record<string, unknown> | undefined)?.toXPx)).toBeCloseTo(180, 0);
  });

  it('rewrites a peak scored again, dropping the target when it no longer counts', () => {
    const log = new TrackLog();
    const peak = {
      trackId: 3,
      classId: 1,
      tSec: 4,
      detectedSec: 4.1,
      xPx: 700,
      yPx: 210,
      rmsPx: 1,
      samples: 5,
    };
    const record = log.peak(peak, 'hit', { xPx: 690, yPx: 200, radiusPx: 40, distPx: 14 });
    log.rescorePeak(record, peak, 'low');
    const [low] = log.toJSON(meta).records;
    expect(low).toMatchObject({ k: 'p', res: 'low' });
    for (const key of ['tx', 'ty', 'r', 'd']) expect(low).not.toHaveProperty(key);
    log.rescorePeak(record, peak, 'miss', { xPx: 600, yPx: 200, radiusPx: 40, distPx: 100 });
    expect(log.toJSON(meta).records[0]).toMatchObject({ res: 'miss', tx: 600, d: 100 });
  });
});

describe('the tracking zone in the log', () => {
  const meta = { clip: 'c', widthPx: 100, heightPx: 100, options: {} };
  const zone = { x1: 0, y1: 0, x2: 50, y2: 50 };

  it('is recorded when it changes, and again after clearing', () => {
    const log = new TrackLog();
    log.zone(0, null);
    log.zone(1, zone);
    log.zone(2, zone);
    log.zone(3, null);
    expect(log.toJSON(meta).records.map((r) => r.k === 'z' && r.t)).toEqual([0, 1, 3]);
    log.clear();
    log.zone(4, null);
    expect(log.length).toBe(1);
  });

  it('survives the oldest records being dropped', () => {
    const log = new TrackLog(10);
    log.zone(0, zone);
    for (let i = 1; i <= 30; i++) log.note(i, 'x');
    expect(log.toJSON(meta).records[0]).toEqual({ k: 'z', t: 0, zone: [0, 0, 50, 50] });
  });

  it('is applied to boxes and blobs for a replay', () => {
    const log = new TrackLog();
    const box = (x: number, classId: number) => ({
      x1: x,
      y1: 10,
      x2: x + 10,
      y2: 20,
      score: 1,
      classId,
    });
    log.detections(0, 0, [box(80, 1), box(10, 2)]);
    log.zone(1, zone);
    log.detections(1, 1, [box(80, 1), box(10, 2)]);
    log.blob(1, 1, 7, { xPx: 80, yPx: 10, pixels: 5 });
    log.zone(2, null);
    log.blob(2, 2, 7, { xPx: 80, yPx: 10, pixels: 5 });
    const out = applyZone(log.toJSON(meta).records);
    expect(out[0]).toMatchObject({ cls: [1, 2] });
    expect(out[2]).toMatchObject({ boxes: [[10, 10, 20, 20, 1]], cls: [2] });
    expect(out[3]).toMatchObject({ x: null, y: null });
    expect(out[5]).toMatchObject({ x: 80, y: 10 });
  });
});
