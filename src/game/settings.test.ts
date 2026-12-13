import { describe, expect, it } from 'vitest';
import { maxBpm } from './metronome';
import { defaultSettings, parseSettings, serializeSettings, type Settings } from './settings';

const full: Settings = {
  version: 2,
  mirror: false,
  source: 'camera',
  boxVisible: true,
  targetsVisible: true,
  box: { x1: 100, y1: 50, x2: 900, y2: 600, frameWidthPx: 1280, frameHeightPx: 720 },
  target: { xFrac: 0.6, yFrac: 0.1 },
  radiusFrac: 0.12,
  trailStyle: 4,
  drillSec: 90,
  scoreMode: 'hits',
  hudVisible: true,
  ballCount: 5,
  pattern: '552',
  colorSearch: false,
  trailFadeSec: 45,
  autoCorrect: false,
  roundMode: 'sniper',
  bpm: 150,
  metronomePulse: false,
  metronomeRipple: false,
  metronomeTail: false,
  arcadePopups: false,
  visibleTrails: true,
  missSound: true,
};

describe('settings', () => {
  it('round-trips', () => {
    expect(parseSettings(serializeSettings(full))).toEqual(full);
  });

  it('gives the defaults for nothing, bad JSON, an unknown version or a non-object', () => {
    expect(parseSettings(null)).toEqual(defaultSettings);
    expect(parseSettings('{oops')).toEqual(defaultSettings);
    expect(parseSettings(JSON.stringify({ ...full, version: 3 }))).toEqual(defaultSettings);
    expect(parseSettings(JSON.stringify({ ...full, version: 0 }))).toEqual(defaultSettings);
    expect(parseSettings(JSON.stringify({ ...full, version: '2' }))).toEqual(defaultSettings);
    expect(parseSettings('[1,2]')).toEqual(defaultSettings);
    expect(parseSettings('null')).toEqual(defaultSettings);
  });

  it('keeps the good fields when others are wrong', () => {
    const got = parseSettings(
      JSON.stringify({ ...full, mirror: 'yes', box: { x1: 1 }, target: { xFrac: 'a', yFrac: 1 } }),
    );
    expect(got.mirror).toBe(true); // the default
    expect(got.box).toBeNull();
    expect(got.target).toBeNull();
    expect(got.source).toBe('camera');
    expect(got.radiusFrac).toBe(0.12);
  });

  it('has the miss sound off unless it was saved on', () => {
    expect(parseSettings(JSON.stringify({ version: 2 })).missSound).toBe(false);
    expect(parseSettings(JSON.stringify({ version: 2, missSound: 'yes' })).missSound).toBe(false);
    expect(parseSettings(JSON.stringify({ version: 2, missSound: true })).missSound).toBe(true);
  });

  it('has visible arcs off unless they were saved on', () => {
    expect(parseSettings(JSON.stringify({ version: 2 })).visibleTrails).toBe(false);
    expect(parseSettings(JSON.stringify({ version: 2, visibleTrails: 'yes' })).visibleTrails).toBe(
      false,
    );
    expect(parseSettings(JSON.stringify({ version: 2, visibleTrails: true })).visibleTrails).toBe(
      true,
    );
  });

  it('has auto-correct on unless it was saved off', () => {
    expect(parseSettings(JSON.stringify({ version: 2 })).autoCorrect).toBe(true);
    expect(parseSettings(JSON.stringify({ version: 2, autoCorrect: false })).autoCorrect).toBe(
      false,
    );
  });

  it('has the metronome off at 120 BPM with its effects on, and clamps the BPM', () => {
    const got = parseSettings(JSON.stringify({ version: 2 }));
    expect(got).toMatchObject({
      roundMode: 'basic',
      bpm: 120,
      metronomePulse: true,
      metronomeRipple: true,
      metronomeTail: true,
    });
    expect(parseSettings(JSON.stringify({ version: 2, bpm: 9999 })).bpm).toBe(maxBpm);
    expect(parseSettings(JSON.stringify({ version: 2, bpm: 'fast' })).bpm).toBe(120);
  });

  it('reads the metronome switch of an older save as beat mode', () => {
    const mode = (saved: object) =>
      parseSettings(JSON.stringify({ version: 2, ...saved })).roundMode;
    expect(mode({ metronomeOn: true })).toBe('beat');
    expect(mode({ metronomeOn: false })).toBe('basic');
    expect(mode({ metronomeOn: true, roundMode: 'sniper' })).toBe('sniper');
    expect(mode({ roundMode: 'zen' })).toBe('basic');
  });

  it('rejects a box with a missing or non-positive frame or a non-finite number', () => {
    for (const box of [
      { ...full.box, frameWidthPx: 0 },
      { ...full.box, frameHeightPx: -1 },
      { ...full.box, x2: null },
      { ...full.box, y1: 'top' },
    ]) {
      expect(parseSettings(JSON.stringify({ ...full, box })).box).toBeNull();
    }
  });

  it('drops a target that is not finite or absurdly far away', () => {
    for (const target of [
      { xFrac: Infinity, yFrac: 0 },
      { xFrac: -1, yFrac: 0 },
      { xFrac: 1e9, yFrac: 0 },
      { xFrac: 0.5, yFrac: -1e9 },
    ]) {
      expect(parseSettings(JSON.stringify({ ...full, target })).target).toBeNull();
    }
    expect(
      parseSettings(JSON.stringify({ ...full, target: { xFrac: 0.5, yFrac: -0.2 } })).target,
    ).not.toBeNull();
  });

  it('keeps a saved target when there is no box', () => {
    expect(parseSettings(serializeSettings({ ...full, box: null })).target).toEqual(full.target);
  });

  it('keeps the trail fade in range', () => {
    expect(parseSettings(JSON.stringify({ ...full, trailFadeSec: 1 })).trailFadeSec).toBe(5);
    expect(parseSettings(JSON.stringify({ ...full, trailFadeSec: 999 })).trailFadeSec).toBe(120);
    expect(parseSettings(JSON.stringify({ ...full, trailFadeSec: 'x' })).trailFadeSec).toBe(30);
  });

  it('keeps the radius in the slider range, and an unknown source as none', () => {
    expect(parseSettings(JSON.stringify({ ...full, radiusFrac: 5 })).radiusFrac).toBe(0.25);
    expect(parseSettings(JSON.stringify({ ...full, radiusFrac: 0 })).radiusFrac).toBe(0.02);
    expect(parseSettings(JSON.stringify({ ...full, radiusFrac: 'x' })).radiusFrac).toBe(0.1);
    expect(parseSettings(JSON.stringify({ ...full, source: 'tv' })).source).toBeNull();
  });

  it('reads a setup saved with difficulty presets: the selected preset radius is the radius', () => {
    const old: Record<string, unknown> = {
      ...full,
      difficulty: 'hard',
      presetRadii: { easy: 0.2, medium: 0.12, hard: 0.05 },
    };
    delete old.radiusFrac;
    expect(parseSettings(JSON.stringify(old)).radiusFrac).toBe(0.05);
    old.difficulty = 'custom';
    expect(parseSettings(JSON.stringify(old)).radiusFrac).toBe(0.1);
  });

  it('keeps a trail look 0-5 and takes anything else as the default', () => {
    expect(parseSettings(serializeSettings(full)).trailStyle).toBe(4);
    expect(parseSettings(JSON.stringify({ ...full, trailStyle: 0 })).trailStyle).toBe(0);
    expect(parseSettings(JSON.stringify({ ...full, trailStyle: 9 })).trailStyle).toBe(2);
    expect(parseSettings(JSON.stringify({ ...full, trailStyle: '3' })).trailStyle).toBe(2);
    const old: Record<string, unknown> = { ...full };
    delete old.trailStyle;
    expect(parseSettings(JSON.stringify(old)).trailStyle).toBe(2);
  });

  it('keeps a drill length on offer and defaults to 60 s otherwise', () => {
    expect(parseSettings(serializeSettings(full)).drillSec).toBe(90);
    expect(parseSettings(JSON.stringify({ ...full, drillSec: 45 })).drillSec).toBe(60);
    expect(parseSettings(JSON.stringify({ ...full, drillSec: 0 })).drillSec).toBe(0);
    const old: Record<string, unknown> = { ...full };
    delete old.drillSec;
    expect(parseSettings(JSON.stringify(old)).drillSec).toBe(60);
  });

  it('takes an unknown or missing score mode as points', () => {
    expect(parseSettings(JSON.stringify({ ...full, scoreMode: 'x' })).scoreMode).toBe('points');
    const old: Record<string, unknown> = { ...full };
    delete old.scoreMode;
    expect(parseSettings(JSON.stringify(old)).scoreMode).toBe('points');
    expect(parseSettings(serializeSettings(full)).scoreMode).toBe('hits');
  });

  it('keeps the tracker HUD off unless a save says true', () => {
    expect(defaultSettings.hudVisible).toBe(false);
    expect(parseSettings(JSON.stringify({ ...full, hudVisible: 'yes' })).hudVisible).toBe(false);
    const old: Record<string, unknown> = { ...full };
    delete old.hudVisible; // saved before the switch existed
    expect(parseSettings(JSON.stringify(old)).hudVisible).toBe(false);
    expect(parseSettings(serializeSettings(full)).hudVisible).toBe(true);
  });

  it('juggles 3 balls unless a save says 4 or 5 (SPEC 7.1)', () => {
    expect(defaultSettings.ballCount).toBe(3);
    expect(parseSettings(serializeSettings(full)).ballCount).toBe(5);
    expect(parseSettings(JSON.stringify({ ...full, ballCount: 4 })).ballCount).toBe(4);
    for (const bad of [2, 6, 4.5, '4', null, 'five']) {
      expect(parseSettings(JSON.stringify({ ...full, ballCount: bad })).ballCount).toBe(3);
    }
    const old: Record<string, unknown> = { ...full };
    delete old.ballCount; // saved before the setting existed
    expect(parseSettings(JSON.stringify(old)).ballCount).toBe(3);
  });

  it('keeps the color search off unless it was switched on', () => {
    expect(defaultSettings.colorSearch).toBe(false);
    expect(parseSettings(JSON.stringify({ ...full, colorSearch: 'yes' })).colorSearch).toBe(false);
    const old: Partial<Settings> = { ...full };
    delete old.colorSearch; // saved before the switch existed
    expect(parseSettings(JSON.stringify(old)).colorSearch).toBe(false);
    expect(parseSettings(serializeSettings({ ...full, colorSearch: true })).colorSearch).toBe(true);
    expect(parseSettings(serializeSettings({ ...full, colorSearch: false })).colorSearch).toBe(
      false,
    );
  });

  it('a version 1 save keeps the user choices but takes the new key defaults', () => {
    const old = { ...full, version: 1, colorSearch: true, mirror: false, hudVisible: true };
    const got = parseSettings(JSON.stringify(old));
    expect(got.version).toBe(2);
    expect(got.colorSearch).toBe(false); // the new default, though the user had it on
    expect(got.mirror).toBe(false); // everything else is kept
    expect(got.hudVisible).toBe(true);
    expect(got.source).toBe('camera');
    // Saved under the new version, a choice is kept again.
    expect(parseSettings(serializeSettings({ ...full, colorSearch: true })).colorSearch).toBe(true);
  });

  it('parsing does not change the shared defaults', () => {
    expect(parseSettings(null).radiusFrac).toBe(0.1);
    expect(defaultSettings.radiusFrac).toBe(0.1);
  });
});
