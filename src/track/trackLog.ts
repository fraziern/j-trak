/**
 * The track log: what the tracker saw and decided, to replay or study a bad moment after the
 * fact (SPEC 2.8, first version). Pure: no DOM, no clock; every time is a media time in seconds,
 * every position is in unmirrored video pixels.
 *
 * Records, in the order they happened:
 *  - `f` a frame: `t`, and each track `[id, x, y, vx, vy, status, coastSec]` after advancing;
 *  - `d` a detector result: `now` (the frame being shown when it arrived), `t` (the frame it is
 *    of), boxes `[x1, y1, x2, y2, score]` plus `hueDeg, saturation` when the box has a color, and
 *    `cls`: the model's class id of each box (for the ball model, its color: 0 red, 1 green, 2 blue);
 *  - `b` a color-search answer: `now`, `t`, `id`, and `x`, `y`, `px` (colored pixels), or null;
 *  - `e` a tracker decision (a restart, an ignored blob, a birth, a death): see `TrackEvent`;
 *  - `n` a note: a seek or jump, or the moment the log was saved;
 *  - `z` the tracking zone (SPEC 5.2b) from here on: `[x1, y1, x2, y2]`, or null for none. `d` and
 *    `b` records hold everything, so a replay has to apply it (`applyZone`).
 * It keeps the most recent `maxRecords`, dropping the oldest in blocks.
 */
import { detectionsInZone, inZone } from '../game/trackingZone';
import type { PatternBox } from '../game/patternBox';
import type { Peak } from './peakDetector';
import type { Track, TrackEvent, TrackStatus } from './trackManager';

export type LogRecord =
  | { k: 'f'; t: number; tracks: LogTrack[] }
  | { k: 'd'; now: number; t: number; boxes: number[][]; cls?: number[] }
  | {
      k: 'b';
      now: number;
      t: number;
      id: number;
      x: number | null;
      y: number | null;
      px: number | null;
    }
  | ({ k: 'e' } & Record<string, number | string | boolean>)
  | { k: 'n'; t: number; what: string }
  | { k: 'z'; t: number; zone: number[] | null }
  | {
      /** A peak (SPEC 3.1): apex time, when it was detected, where, and what scoring did with it. */
      k: 'p';
      t: number;
      det: number;
      id: number;
      cls: number;
      x: number;
      y: number;
      rms: number;
      res: PeakOutcome;
      /** The target it was scored against (hit, miss), and the distance to its center. */
      tx?: number;
      ty?: number;
      r?: number;
      d?: number;
    };

/** What scoring did with a peak: hit, miss, ignored as a low pass, or not scored (targets off). */
export type PeakOutcome = 'hit' | 'miss' | 'low' | 'off';

/** `[id, x, y, vx, vy, status, coastSec]`, positions in px, velocities in px/s, rounded. */
export type LogTrack = [number, number, number, number, number, string, number];

export interface TrackLogMeta {
  clip: string;
  widthPx: number;
  heightPx: number;
  /** Tracker options in force, so the run can be reproduced. */
  options: Record<string, unknown>;
  /** The app build (git version), so a log can be tied to the models published at that commit. */
  app?: string;
  /** The detector as it ran when the log was saved; absent when it was off, or in older logs. */
  detector?: DetectorInfo;
}

/** What ran the detections of a log (`DetectionController.info`). */
export interface DetectorInfo {
  /** The model that ran (on WASM, the WASM variant of the one selected). */
  model: string;
  /** The model chosen in the menu, when `model` is its variant. */
  selected: string;
  inputSizePx: number;
  backend: string;
  gpu: string | null;
  /** The model came from fixtures-private/models/ (`?trialmodels`), not the published one. */
  trial: boolean;
  /** Why WebGPU fell back to WASM, when it did. */
  fallbackReason: string | null;
}

const statusLetter: Record<TrackStatus, string> = { tentative: 't', active: 'a', dormant: 'h' };

const round = (v: number, places = 0): number => {
  const m = 10 ** places;
  return Math.round(v * m) / m;
};

const roundSec = (tSec: number): number => round(tSec, 3);
const roundTenth = (px: number): number => round(px, 1);

/** A box as a log keeps it, `[x1, y1, x2, y2]` in whole pixels, and back. */
const boxToLog = (b: PatternBox): number[] => [b.x1, b.y1, b.x2, b.y2].map((v) => round(v));
const boxFromLog = ([x1 = 0, y1 = 0, x2 = 0, y2 = 0]: readonly number[]): PatternBox => ({
  x1,
  y1,
  x2,
  y2,
});

/** The circle a peak was scored against, and the peak's distance to its center. */
export interface ScoredTarget {
  xPx: number;
  yPx: number;
  radiusPx: number;
  distPx: number;
}

export class TrackLog {
  private records: LogRecord[] = [];
  /** The zone last recorded, as JSON; undefined before the first. */
  private lastZone: string | undefined;

  constructor(private readonly maxRecords = 120_000) {}

  get length(): number {
    return this.records.length;
  }

  clear(): void {
    this.records = [];
    this.lastZone = undefined;
  }

  /** The tracks after advancing to the frame at `tSec`. */
  frame(tSec: number, tracks: readonly Track[]): void {
    this.add({
      k: 'f',
      t: roundSec(tSec),
      tracks: tracks.map((t) => [
        t.id,
        round(t.xPx),
        round(t.yPx),
        round(t.vxPxPerS),
        round(t.vyPxPerS),
        statusLetter[t.status],
        roundSec(t.coastSec),
      ]),
    });
  }

  /** A detector result for the frame at `tSec`, arriving while `nowSec` was on screen. */
  detections(
    nowSec: number,
    tSec: number,
    boxes: readonly {
      x1: number;
      y1: number;
      x2: number;
      y2: number;
      score: number;
      hueDeg?: number;
      saturation?: number;
      classId?: number;
    }[],
  ): void {
    this.add({
      k: 'd',
      now: roundSec(nowSec),
      t: roundSec(tSec),
      boxes: boxes.map((b) => {
        const box = [...boxToLog(b), round(b.score, 2)];
        // The box's LED color, when it has one: hue in degrees, saturation 0-1.
        return b.hueDeg === undefined || b.saturation === undefined
          ? box
          : [...box, round(b.hueDeg), round(b.saturation, 2)];
      }),
      ...(boxes.length > 0 && boxes.every((b) => b.classId !== undefined)
        ? { cls: boxes.map((b) => b.classId ?? 0) }
        : {}),
    });
  }

  /** A color-search answer: the blob found for track `id`, or null when it found none. */
  blob(
    nowSec: number,
    tSec: number,
    id: number,
    blob: { xPx: number; yPx: number; pixels: number } | null,
  ): void {
    this.add({
      k: 'b',
      now: roundSec(nowSec),
      t: roundSec(tSec),
      id,
      ...(blob === null
        ? { x: null, y: null, px: null }
        : { x: round(blob.xPx), y: round(blob.yPx), px: blob.pixels }),
    });
  }

  event(e: TrackEvent): void {
    const rounded: Record<string, number | string | boolean> = { k: 'e' };
    for (const [key, value] of Object.entries(
      e as unknown as Record<string, number | string | boolean>,
    )) {
      rounded[key] = typeof value === 'number' ? round(value, key.endsWith('Sec') ? 3 : 0) : value;
    }
    this.add(rounded as LogRecord);
  }

  /** A peak and its outcome; `target` is the circle it was scored against, if it was. */
  peak(peak: Peak, outcome: PeakOutcome, target?: ScoredTarget): LogRecord {
    const record = this.peakRecord(peak, outcome, target);
    this.add(record);
    return record;
  }

  /** Rewrites a logged peak that was scored again (SPEC 5.9). */
  rescorePeak(record: LogRecord, peak: Peak, outcome: PeakOutcome, target?: ScoredTarget): void {
    for (const key of ['tx', 'ty', 'r', 'd']) Reflect.deleteProperty(record, key);
    Object.assign(record, this.peakRecord(peak, outcome, target));
  }

  private peakRecord(peak: Peak, outcome: PeakOutcome, target?: ScoredTarget): LogRecord {
    return {
      k: 'p',
      t: roundSec(peak.tSec),
      det: roundSec(peak.detectedSec),
      id: peak.trackId,
      cls: peak.classId,
      x: roundTenth(peak.xPx),
      y: roundTenth(peak.yPx),
      rms: roundTenth(peak.rmsPx),
      res: outcome,
      ...(target === undefined
        ? {}
        : {
            tx: roundTenth(target.xPx),
            ty: roundTenth(target.yPx),
            r: roundTenth(target.radiusPx),
            d: roundTenth(target.distPx),
          }),
    };
  }

  note(tSec: number, what: string): void {
    this.add({ k: 'n', t: roundSec(tSec), what });
  }

  /** The tracking zone in force; recorded only when it changes. */
  zone(tSec: number, zone: PatternBox | null): void {
    const value = zone === null ? null : boxToLog(zone);
    const key = JSON.stringify(value);
    if (key === this.lastZone) return;
    this.lastZone = key;
    this.add({ k: 'z', t: roundSec(tSec), zone: value });
  }

  /** Everything as a plain object, ready for `JSON.stringify`. */
  toJSON(meta: TrackLogMeta): {
    format: string;
    version: number;
    meta: TrackLogMeta;
    records: LogRecord[];
  } {
    return { format: 'juggle-targets-track-log', version: 1, meta, records: this.records };
  }

  private add(record: LogRecord): void {
    this.records.push(record);
    if (this.records.length > this.maxRecords) {
      const dropped = this.records.splice(0, Math.ceil(this.maxRecords / 10));
      // The zone in force at the new start must survive, or a replay would begin without it.
      const zone = dropped.reverse().find((r) => r.k === 'z');
      if (zone !== undefined) this.records.unshift(zone);
    }
  }
}

/** The fields of a log record that the zone concerns (the replay tools type records loosely). */
interface ZonedRecord {
  k: string;
  zone?: number[] | null;
  boxes?: number[][];
  cls?: number[];
  x?: number | null;
  y?: number | null;
}

/**
 * The records as the tracker saw them live: boxes outside the zone in force are removed and blobs
 * outside it read as not found. Same length and order as the input.
 */
export function applyZone<T extends { k: string }>(records: readonly T[]): T[] {
  let zone: PatternBox | null = null;
  return records.map((record) => {
    const r = record as T & ZonedRecord;
    if (r.k === 'z') {
      zone = r.zone ? boxFromLog(r.zone) : null;
    } else if (zone !== null && r.k === 'd' && r.boxes !== undefined) {
      const all = r.boxes.map((b, i) => ({ b, i, box: boxFromLog(b) }));
      const kept = detectionsInZone(zone, all);
      return {
        ...r,
        boxes: kept.map((k) => k.b),
        ...(r.cls === undefined ? {} : { cls: kept.map((k) => r.cls?.[k.i] ?? 0) }),
      };
    } else if (zone !== null && r.k === 'b' && r.x != null && r.y != null) {
      if (!inZone(zone, r.x, r.y)) return { ...r, x: null, y: null };
    }
    return r;
  });
}
