/**
 * The setup that survives a reload (SPEC 5.1). Pure: no DOM, no storage; `ui/settingsStore.ts`
 * reads and writes the text. Everything is in unmirrored video pixels or fractions of the box, as
 * elsewhere; the box also records the frame it was drawn on, so another frame size scales it.
 */
import { defaultBallCount, isBallCount, type BallCount } from './ballCount';
import { defaultDrillSec, parseDrillSec } from './drill';
import { parsePattern } from './history';
import { defaultTrailStyle, isTrailStyle, type TrailStyle } from './trailShape';
import { isScoreMode, type ScoreMode } from './stats';
import type { PatternBox } from './patternBox';
import { clampBpm, defaultBpm } from './metronome';
import { clampFadeSec, defaultFadeSec } from './practice';
import { clampRadiusFrac, defaultRadiusFrac } from './targets';
import { isRoundMode, type RoundMode } from './roundMode';

/**
 * Bump this when the default of a key advanced tracking or detection setting changes and users
 * should get it even if they saved another value: settings saved under an older version (down to
 * `oldestSettingsVersion`) keep everything except the fields in `resetOnNewVersion`, which take
 * the new defaults. Add the changed field there and describe the change below.
 *
 * - 2 (2026-12-07): `colorSearch` is off by default (SPEC 3.9). The detector model is not saved,
 *   so it always starts at the default and needs no migration.
 *
 * A new field with a default (`ballCount`, SPEC 7.1) needs no bump: an older save lacks it and
 * parses to the default.
 */
export const settingsVersion = 2;
const oldestSettingsVersion = 1;
const resetOnNewVersion = ['colorSearch'] as const satisfies readonly (keyof Settings)[];

/** A saved target farther than this many box widths/heights from the box is not believed. */
const maxTargetFrac = 50;

export type SourceKind = 'file' | 'camera';

export interface SavedBox extends PatternBox {
  /** The frame the box was in. */
  frameWidthPx: number;
  frameHeightPx: number;
}

export interface Settings {
  version: typeof settingsVersion;
  mirror: boolean;
  /** The source in use when last saved. A clip cannot be reopened by itself; the camera can. */
  source: SourceKind | null;
  boxVisible: boolean;
  targetsVisible: boolean;
  box: SavedBox | null;
  /** The target (`Target` without the radius): half-box widths from the center line, box heights from the top. Null while it was never made or moved (the default is then rebuilt from the box). */
  target: { xFrac: number; yFrac: number } | null;
  /** The target radius, in box widths: set by dragging a circle's edge or with the slider. */
  radiusFrac: number;
  /** The feedback trail look, 0 for none (SPEC 5.5). */
  trailStyle: TrailStyle;
  /** The timed drill's length in seconds, 0 for none (SPEC 5.4). */
  drillSec: number;
  /** What the big score counts (SPEC 6.4). */
  scoreMode: ScoreMode;
  /** The tracker HUD is shown (SPEC 6.2). */
  hudVisible: boolean;
  /** How many balls the player juggles (SPEC 7.1): the tracker is stricter about new tracks once it knows this many. */
  ballCount: BallCount;
  /** The pattern saved with each round, such as "552"; empty for none (SPEC 8.4). */
  pattern: string;
  /** The color search refines each ball's position between detections (SPEC 2.5); off (the default), only the detector measures: on, it cost peaks on dim and washed-out clips (SPEC 3.9). */
  colorSearch: boolean;
  /** How long a practice dot stays, in seconds (SPEC 5.2). */
  trailFadeSec: number;
  /** The targets are shifted to fit the throws early in each run (SPEC 5.9). */
  autoCorrect: boolean;
  /** Basic, beat (the metronome, SPEC 5.10) or sniper (shrinking targets, SPEC 5.12). */
  roundMode: RoundMode;
  bpm: number;
  /** Targets and trails pulse with each tick. */
  metronomePulse: boolean;
  /** A ripple on hits scored on tempo. */
  metronomeRipple: boolean;
  /** The ticks get a soft reverb tail while the throw rate is on tempo. */
  metronomeTail: boolean;
  /** Arcade-style popups and sounds (SPEC 5.11). */
  arcadePopups: boolean;
  /** Keep the arc of each scored throw on screen during a round (SPEC 8.1); off by default. */
  visibleTrails: boolean;
  /** A low thud for each scored miss; off by default. */
  missSound: boolean;
}

export const defaultSettings: Settings = {
  version: settingsVersion,
  mirror: true,
  source: null,
  boxVisible: false,
  targetsVisible: false,
  box: null,
  target: null,
  radiusFrac: defaultRadiusFrac,
  trailStyle: defaultTrailStyle,
  drillSec: defaultDrillSec,
  scoreMode: 'points',
  hudVisible: false,
  ballCount: defaultBallCount,
  pattern: '',
  colorSearch: false,
  trailFadeSec: defaultFadeSec,
  autoCorrect: true,
  roundMode: 'basic',
  bpm: defaultBpm,
  metronomePulse: true,
  metronomeRipple: true,
  metronomeTail: true,
  arcadePopups: true,
  visibleTrails: false,
  missSound: false,
};

export function serializeSettings(settings: Settings): string {
  return JSON.stringify(settings);
}

const isRecord = (v: unknown): v is Record<string, unknown> =>
  typeof v === 'object' && v !== null && !Array.isArray(v);
const finite = (v: unknown): v is number => typeof v === 'number' && Number.isFinite(v);

function parseBox(v: unknown): SavedBox | null {
  if (!isRecord(v)) return null;
  const { x1, y1, x2, y2, frameWidthPx, frameHeightPx } = v;
  if (!finite(x1) || !finite(y1) || !finite(x2) || !finite(y2)) return null;
  if (!finite(frameWidthPx) || !finite(frameHeightPx)) return null;
  if (!(frameWidthPx > 0) || !(frameHeightPx > 0)) return null;
  return { x1, y1, x2, y2, frameWidthPx, frameHeightPx };
}

/**
 * The saved radius. Setups from before 6.10 kept one radius per difficulty preset: take the
 * selected preset's, or the one `radiusFrac` of the oldest saves.
 */
function savedRadius(raw: Record<string, unknown>): unknown {
  if (raw.radiusFrac !== undefined) return raw.radiusFrac;
  const radii = raw.presetRadii;
  if (isRecord(radii) && typeof raw.difficulty === 'string') return radii[raw.difficulty];
  return undefined;
}

/**
 * Settings from stored text. Anything unreadable (bad JSON, another version, a field of the wrong
 * type) gives the defaults for that field, never an error: a bad save must not stop the app.
 */
export function parseSettings(text: string | null): Settings {
  if (text === null) return defaultSettings;
  let parsed: unknown;
  try {
    parsed = JSON.parse(text);
  } catch {
    return defaultSettings;
  }
  if (
    !isRecord(parsed) ||
    typeof parsed.version !== 'number' ||
    parsed.version < oldestSettingsVersion ||
    parsed.version > settingsVersion
  )
    return defaultSettings;
  const raw: Record<string, unknown> = { ...parsed };
  if (parsed.version < settingsVersion) {
    // An older save: the user's layout and preferences stay, the key defaults are renewed.
    for (const field of resetOnNewVersion) raw[field] = defaultSettings[field];
  }
  const target = raw.target;
  return {
    version: settingsVersion,
    mirror: typeof raw.mirror === 'boolean' ? raw.mirror : defaultSettings.mirror,
    source: raw.source === 'file' || raw.source === 'camera' ? raw.source : null,
    boxVisible: raw.boxVisible === true,
    targetsVisible: raw.targetsVisible === true,
    box: parseBox(raw.box),
    target:
      isRecord(target) &&
      finite(target.xFrac) &&
      finite(target.yFrac) &&
      target.xFrac >= 0 &&
      target.xFrac <= maxTargetFrac &&
      Math.abs(target.yFrac) <= maxTargetFrac
        ? { xFrac: target.xFrac, yFrac: target.yFrac }
        : null,
    radiusFrac: clampRadiusFrac(savedRadius(raw), defaultRadiusFrac),
    trailStyle: isTrailStyle(raw.trailStyle) ? raw.trailStyle : defaultTrailStyle,
    drillSec: parseDrillSec(raw.drillSec),
    scoreMode: isScoreMode(raw.scoreMode) ? raw.scoreMode : defaultSettings.scoreMode,
    hudVisible: raw.hudVisible === true,
    ballCount: isBallCount(raw.ballCount) ? raw.ballCount : defaultBallCount,
    pattern: parsePattern(raw.pattern),
    colorSearch: raw.colorSearch === true,
    trailFadeSec: finite(raw.trailFadeSec) ? clampFadeSec(raw.trailFadeSec) : defaultFadeSec,
    autoCorrect: raw.autoCorrect !== false,
    // Saves from before the modes had a metronome switch: on is beat mode.
    roundMode: isRoundMode(raw.roundMode)
      ? raw.roundMode
      : raw.metronomeOn === true
        ? 'beat'
        : 'basic',
    bpm: finite(raw.bpm) ? clampBpm(raw.bpm) : defaultBpm,
    metronomePulse: raw.metronomePulse !== false,
    metronomeRipple: raw.metronomeRipple !== false,
    metronomeTail: raw.metronomeTail !== false,
    arcadePopups: raw.arcadePopups !== false,
    visibleTrails: raw.visibleTrails === true,
    missSound: raw.missSound === true,
  };
}
