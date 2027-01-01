/**
 * What is kept of a finished round besides its record (SPEC 8.3): its throws, trail arcs, the
 * start still and the numbers the round dashboard shows, so the dashboard can be opened again
 * from Round history. Also the export file of the history. Pure: no DOM, no storage.
 */
import { isRecord } from '../util/isRecord';
import { parseRound, type RoundRecord } from './history';
import type { RoundThrow } from './roundLog';
import type { ScoreMode, StatsSummary } from './stats';
import type { TargetPair } from './targets';
import type { Arc } from './throwArcs';

export interface RoundDetail {
  throws: RoundThrow[];
  /** Seconds of footage the round covered. */
  endSec: number;
  mode: ScoreMode;
  mirrored: boolean;
  targets: TargetPair | null;
  frame: { widthPx: number; heightPx: number };
  /** A data URL of the frame at the start of the round, or null. */
  stillUrl: string | null;
  arcs: Arc[];
  summary: StatsSummary;
  metronomeBpm?: number;
}

/** A round as stored and exported: its record, and its detail when it was kept. */
export interface StoredRound {
  record: RoundRecord;
  detail: RoundDetail | null;
}

export const exportVersion = 1;

const num = (v: unknown): v is number => typeof v === 'number' && Number.isFinite(v);

const isThrow = (v: unknown): boolean =>
  isRecord(v) &&
  num(v.tSec) &&
  num(v.segment) &&
  (v.side === 'left' || v.side === 'right') &&
  typeof v.hit === 'boolean' &&
  num(v.score) &&
  num(v.xPx) &&
  num(v.yPx) &&
  num(v.upRadii) &&
  num(v.outRadii);

const isCircle = (v: unknown): boolean =>
  isRecord(v) && num(v.xPx) && num(v.yPx) && num(v.radiusPx) && v.radiusPx > 0;

const maybeNum = (v: unknown): boolean => v === null || num(v);

const isSide = (v: unknown): boolean =>
  isRecord(v) && num(v.scored) && num(v.hits) && num(v.score) && maybeNum(v.accuracy);

/** Every field of a `StatsSummary`: the dashboard reads them all. */
const isSummary = (v: unknown): boolean =>
  isRecord(v) &&
  [
    v.scored,
    v.hits,
    v.misses,
    v.totalScore,
    v.streak,
    v.bestStreak,
    v.onTempo,
    v.fast,
    v.slow,
  ].every(num) &&
  [v.accuracy, v.meanScore, v.heightStdPx, v.heightBiasPx].every(maybeNum) &&
  isSide(v.left) &&
  isSide(v.right);

const isPoint = (v: unknown): boolean => isRecord(v) && num(v.xPx) && num(v.yPx);

const isArc = (v: unknown): boolean =>
  isRecord(v) &&
  isRecord(v.peak) &&
  num(v.peak.tSec) &&
  (v.direction === 'ltr' || v.direction === 'rtl') &&
  Array.isArray(v.points) &&
  v.points.every(isPoint) &&
  num(v.startSec) &&
  num(v.endSec);

/**
 * A stored or imported detail if it has the shape the dashboard needs, else null. The check is
 * for the fields the dashboard reads; a file from elsewhere must not be able to break it.
 */
export function parseDetail(v: unknown): RoundDetail | null {
  if (!isRecord(v)) return null;
  const { frame, targets, summary } = v;
  if (!Array.isArray(v.throws) || !v.throws.every(isThrow)) return null;
  if (!Array.isArray(v.arcs) || !v.arcs.every(isArc)) return null;
  if (!num(v.endSec) || (v.mode !== 'points' && v.mode !== 'hits')) return null;
  if (typeof v.mirrored !== 'boolean') return null;
  if (!isRecord(frame) || !num(frame.widthPx) || !num(frame.heightPx)) return null;
  if (frame.widthPx <= 0 || frame.heightPx <= 0) return null;
  if (targets !== null && !(isRecord(targets) && isCircle(targets.left) && isCircle(targets.right)))
    return null;
  if (
    v.stillUrl !== null &&
    !(typeof v.stillUrl === 'string' && v.stillUrl.startsWith('data:image/'))
  )
    return null;
  if (v.metronomeBpm !== undefined && !num(v.metronomeBpm)) return null;
  if (!isSummary(summary)) return null;
  return v as unknown as RoundDetail;
}

/** The export file's text: every round with its detail, oldest first. */
export function serializeExport(rounds: readonly StoredRound[]): string {
  return JSON.stringify({ version: exportVersion, rounds });
}

/** The rounds in an export file; unreadable text or another version gives none, a bad round is skipped. */
export function parseExport(text: string): StoredRound[] {
  let raw: unknown;
  try {
    raw = JSON.parse(text);
  } catch {
    return [];
  }
  if (!isRecord(raw) || raw.version !== exportVersion || !Array.isArray(raw.rounds)) return [];
  const out: StoredRound[] = [];
  for (const item of raw.rounds as unknown[]) {
    if (!isRecord(item)) continue;
    const record = parseRound(item.record);
    if (record !== null) out.push({ record, detail: parseDetail(item.detail) });
  }
  return out;
}
