/**
 * Session history (SPEC 5.6): one record per finished round, kept locally. Pure: no DOM, no
 * storage; `ui/historyStore.ts` reads and writes the text. The wall-clock time (`endedAtMs`) only
 * labels a record; no physics uses it. A bad save gives an empty history, never an error.
 */
import { isRecord } from '../util/isRecord';

export const historyVersion = 1;
/** The most rounds kept; the oldest are dropped. */
export const maxRecords = 1000;
/** The longest pattern name kept (SPEC 8.4). */
export const maxPatternLength = 24;

/**
 * The player's name for what was juggled, such as "552" or "Mills Mess" (SPEC 8.4): trimmed, runs
 * of spaces made one, cut to `maxPatternLength`. Empty for none, or for anything but a string.
 */
export function parsePattern(v: unknown): string {
  if (typeof v !== 'string') return '';
  return v.replace(/\s+/g, ' ').trim().slice(0, maxPatternLength).trimEnd();
}

/** The pattern names in the rounds, each once, in alphabetical (numbers: numeric) order. */
export function patternsOf(records: readonly RoundRecord[]): string[] {
  return [...new Set(records.flatMap((r) => (r.pattern === undefined ? [] : [r.pattern])))].sort(
    (a, b) => a.localeCompare(b, 'en', { numeric: true }),
  );
}

/**
 * What a round's throws say about consistency and endurance (SPEC 8.2), worked out when the round
 * ends (`game/roundAnalysis.ts`). Null: too few throws to say. Spreads are in target radii.
 */
export interface RoundAnalysis {
  /** RMS distance of the peaks from their targets' centers: accuracy and consistency together. */
  spreadTargetRadii: number | null;
  /** How tightly the peaks cluster about their own means, whatever the targets: consistency alone. */
  spreadOwnRadii: number | null;
  /** The height part of `spreadOwnRadii` (SD). */
  heightSdRadii: number | null;
  /** The sideways part of `spreadOwnRadii` (SD). */
  widthSdRadii: number | null;
  /** Stretches of 2 s or more without a scored throw. */
  drops: number;
  dropsPerMin: number | null;
  /** The most throws in a row without a drop. */
  longestRun: number;
  meanRun: number | null;
  /** Beats per minute, counting only the gaps between throws (drops and pauses left out). */
  bpm: number | null;
  /** How steady the beat is: the SD of the gaps as a percent of their mean. */
  bpmSdPct: number | null;
  /** The share (0–1) of the time from the first throw to the end that was not a drop. */
  activeFrac: number | null;
  /** Accuracy in the last third of the round minus the first third (0–1 scale). */
  accuracyChange: number | null;
  /** `spreadOwnRadii` in the last third minus the first third: positive means getting looser. */
  spreadChange: number | null;
}

export interface RoundRecord {
  /** When the round ended: `Date.now()`, ms since the epoch. */
  endedAtMs: number;
  /** How long it ran, in seconds. */
  durationSec: number;
  /** The length it was set to, 0 for an untimed run. */
  plannedSec: number;
  points: number;
  hits: number;
  throws: number;
  bestStreak: number;
  /** Set only for a round played with the metronome (SPEC 5.10): its BPM and the throws scored on tempo, fast and slow. */
  metronome?: { bpm: number; onTempo: number; fast: number; slow: number };
  /** Rounds saved before SPEC 8.2 have none. */
  analysis?: RoundAnalysis;
  /**
   * The ball count (SPEC 8.3): the pattern's if it is a siteswap, else found from the ball colors;
   * the player can change it (8.4). Rounds saved before it was kept have none.
   */
  balls?: number;
  /** The Pattern setting when the round ended, or as edited since (SPEC 8.4); none if empty. */
  pattern?: string;
  /**
   * Which app played the round (Android SPEC N7). Scores of the two apps are not comparable, so a record from the
   * Android app says so; none means this app, which never writes it. It is kept so a history passes through here intact.
   */
  app?: 'web' | 'android';
  /**
   * The Android app's, for a round with points by the distance in cm (Android SPEC N12). Its points do not compare with
   * others, and this marks them. Not used here; kept so a history passes through intact.
   */
  steadiness?: {
    spreadCm: number | null;
    stops: number;
    nonstopSec: number;
    nonstopMultiplier?: number;
  };
}

/** What the player can change on a saved round (SPEC 8.4). */
export interface RoundEdit {
  /** Undefined: no ball count. */
  balls: number | undefined;
  /** Empty: no pattern. */
  pattern: string;
}

/** A copy of the round with the edit made; everything else is as it was. */
export function editRound(record: RoundRecord, edit: RoundEdit): RoundRecord {
  const out: RoundRecord = { ...record };
  delete out.balls;
  delete out.pattern;
  if (edit.balls !== undefined) out.balls = edit.balls;
  const pattern = parsePattern(edit.pattern);
  if (pattern !== '') out.pattern = pattern;
  return out;
}

export interface HistoryFile {
  version: typeof historyVersion;
  records: RoundRecord[];
}

const count = (v: unknown): v is number => typeof v === 'number' && Number.isFinite(v) && v >= 0;

const maybe = (v: unknown): v is number | null =>
  v === null || (typeof v === 'number' && Number.isFinite(v));

const analysisMaybeKeys = [
  'spreadTargetRadii',
  'spreadOwnRadii',
  'heightSdRadii',
  'widthSdRadii',
  'dropsPerMin',
  'meanRun',
  'bpm',
  'bpmSdPct',
  'activeFrac',
  'accuracyChange',
  'spreadChange',
] as const;

function parseAnalysis(v: unknown): RoundAnalysis | null {
  if (!isRecord(v) || !count(v.drops) || !count(v.longestRun)) return null;
  const out: Record<string, number | null> = { drops: v.drops, longestRun: v.longestRun };
  for (const key of analysisMaybeKeys) {
    const value = v[key];
    if (!maybe(value)) return null;
    out[key] = value;
  }
  return out as unknown as RoundAnalysis;
}

export function parseRound(v: unknown): RoundRecord | null {
  if (!isRecord(v)) return null;
  const { endedAtMs, durationSec, plannedSec, points, hits, throws, bestStreak } = v;
  if (!count(endedAtMs) || !count(durationSec) || !count(plannedSec)) return null;
  if (!count(points) || !count(hits) || !count(throws) || !count(bestStreak)) return null;
  if (hits > throws) return null;
  const record: RoundRecord = {
    endedAtMs,
    durationSec,
    plannedSec,
    points,
    hits,
    throws,
    bestStreak,
  };
  const m = v.metronome;
  if (isRecord(m) && count(m.bpm) && count(m.onTempo) && count(m.fast) && count(m.slow))
    record.metronome = { bpm: m.bpm, onTempo: m.onTempo, fast: m.fast, slow: m.slow };
  if (typeof v.balls === 'number' && Number.isInteger(v.balls) && v.balls >= 1 && v.balls <= 9)
    record.balls = v.balls;
  const pattern = parsePattern(v.pattern);
  if (pattern !== '') record.pattern = pattern;
  const analysis = parseAnalysis(v.analysis);
  if (analysis !== null) record.analysis = analysis;
  if (v.app === 'web' || v.app === 'android') record.app = v.app;
  const s = v.steadiness;
  if (isRecord(s) && maybe(s.spreadCm) && count(s.stops) && count(s.nonstopSec)) {
    record.steadiness = { spreadCm: s.spreadCm, stops: s.stops, nonstopSec: s.nonstopSec };
    if (count(s.nonstopMultiplier)) record.steadiness.nonstopMultiplier = s.nonstopMultiplier;
  }
  return record;
}

/** The saved rounds, oldest first. Unreadable text, another version or a bad record is skipped. */
export function parseHistory(text: string | null): RoundRecord[] {
  if (text === null) return [];
  let raw: unknown;
  try {
    raw = JSON.parse(text);
  } catch {
    return [];
  }
  if (!isRecord(raw) || raw.version !== historyVersion || !Array.isArray(raw.records)) return [];
  const records: RoundRecord[] = [];
  for (const item of raw.records as unknown[]) {
    const record = parseRound(item);
    if (record !== null) records.push(record);
  }
  return records.slice(-maxRecords);
}

export function serializeHistory(records: readonly RoundRecord[]): string {
  const file: HistoryFile = { version: historyVersion, records: records.slice(-maxRecords) };
  return JSON.stringify(file);
}

/** A new list with the round added at the end (the newest), the oldest dropped past the limit. */
export function addRecord(records: readonly RoundRecord[], record: RoundRecord): RoundRecord[] {
  return [...records, record].slice(-maxRecords);
}

/** hits / throws in 0–1, or null before the first throw. */
export function accuracyOf(record: RoundRecord): number | null {
  return record.throws > 0 ? record.hits / record.throws : null;
}

/** The mean of the values, or null for none. */
function mean(values: readonly number[]): number | null {
  return values.length > 0 ? values.reduce((a, b) => a + b, 0) / values.length : null;
}

/** How many of the newest rounds make the "recent" side of the trend, and as many before them. */
export const trendWindow = 5;

export interface HistorySummary {
  rounds: number;
  bestPoints: number;
  /** Mean points per round over all of them. */
  meanPoints: number;
  /** Mean accuracy (0–1) over the rounds that had throws; null if none did. */
  meanAccuracy: number | null;
  /** Mean points of the newest `trendWindow` rounds. */
  recentPoints: number;
  /** Recent mean points minus the mean of the `trendWindow` rounds before them; null until there are more than `trendWindow` rounds. */
  pointsTrend: number | null;
}

/** The totals and trend over the rounds (oldest first); null for none. */
export function summarizeHistory(records: readonly RoundRecord[]): HistorySummary | null {
  if (records.length === 0) return null;
  const points = records.map((r) => r.points);
  const accuracies = records.map(accuracyOf).filter((a): a is number => a !== null);
  const recent = points.slice(-trendWindow);
  const before = points.slice(-2 * trendWindow, -trendWindow);
  const beforeMean = mean(before);
  const recentMean = mean(recent) ?? 0;
  return {
    rounds: records.length,
    bestPoints: Math.max(...points),
    meanPoints: mean(points) ?? 0,
    meanAccuracy: mean(accuracies),
    recentPoints: recentMean,
    pointsTrend: beforeMean === null ? null : recentMean - beforeMean,
  };
}
