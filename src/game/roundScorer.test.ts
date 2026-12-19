import { describe, expect, it } from 'vitest';
import type { Peak } from '../track/peakDetector';
import { TrackLog, type LogRecord } from '../track/trackLog';
import { windowSec } from './autoCorrect';
import { dropSec } from './drop';
import { RoundScorer, type ScoringSetup } from './roundScorer';
import type { TargetPair } from './targets';

const pair: TargetPair = {
  left: { xPx: 400, yPx: 300, radiusPx: 50 },
  right: { xPx: 800, yPx: 300, radiusPx: 50 },
};
const setupWith = (change: Partial<ScoringSetup> = {}): ScoringSetup => ({
  targets: pair,
  radiusScale: 1,
  bpm: null,
  tracks: [],
  gravityPxPerS2: 3000,
  ...change,
});
const peakAt = (xPx: number, yPx: number, tSec = 0): Peak => ({
  ...{ trackId: 1, classId: 0, rmsPx: 0, samples: 5 },
  ...{ xPx, yPx, tSec, detectedSec: tSec + 0.05 },
});

function start(autoCorrect = false) {
  const log = new TrackLog();
  const scorer = new RoundScorer(log);
  const logged = (): LogRecord[] =>
    log.toJSON({ clip: '', widthPx: 0, heightPx: 0, options: {} }).records;
  scorer.begin(autoCorrect);
  scorer.frame(0, false);
  return { scorer, logged };
}

describe('RoundScorer', () => {
  it('counts hits, misses, low passes and the peaks that are not scored', () => {
    const { scorer, logged } = start();
    expect(scorer.score(peakAt(400, 300), setupWith())?.result).toMatchObject({ score: 100 });
    expect(scorer.score(peakAt(500, 300), setupWith())?.result.hit).toBe(false);
    expect(scorer.score(peakAt(400, 500), setupWith())).toBeNull();
    scorer.skip(peakAt(400, 300));
    expect(scorer.peakCounts).toEqual({ hit: 1, miss: 1, low: 1, off: 1 });
    expect(scorer.summary).toMatchObject({ scored: 2, hits: 1, totalScore: 100 });
    expect(scorer.throws.map((t) => t.hit)).toEqual([true, false]);
    expect(logged().map((r) => 'res' in r && r.res)).toEqual(['hit', 'miss', 'low', 'off']);
    scorer.reset();
    expect(scorer.summary.scored).toBe(0);
    expect(scorer.throws).toEqual([]);
    expect(scorer.peakCounts.hit).toBe(1); // for the pass of the clip, not the round
    scorer.resetPeakCounts();
    expect(scorer.peakCounts).toEqual({ hit: 0, miss: 0, low: 0, off: 0 });
  });

  it('judges a throw between rounds without counting it', () => {
    const { scorer, logged } = start();
    expect(scorer.judge(peakAt(400, 300), pair)).toMatchObject({ hit: true, score: 100 });
    expect(scorer.judge(peakAt(500, 300), pair)?.hit).toBe(false);
    expect(scorer.judge(peakAt(400, 500), pair)).toBeNull();
    expect(scorer.summary).toMatchObject({ scored: 0, hits: 0, totalScore: 0, streak: 0 });
    expect(scorer.throws).toEqual([]);
    expect(scorer.arcs.counted()).toEqual([]);
    expect(scorer.peakCounts).toEqual({ hit: 1, miss: 1, low: 1, off: 0 });
    expect(logged().map((r) => 'res' in r && r.res)).toEqual(['hit', 'miss', 'low']);
  });

  it('judges against the shrunken targets of a sniper round', () => {
    const { scorer } = start();
    expect(scorer.score(peakAt(440, 300), setupWith())?.result.hit).toBe(true);
    const shrunk = setupWith({ radiusScale: 0.5 });
    expect(scorer.score(peakAt(440, 300), shrunk)?.result.hit).toBe(false);
  });

  it('classes the throw rate with the metronome, and adds the bonus for staying on it', () => {
    const { scorer } = start();
    const bpm = 180;
    const throwAt = (i: number) =>
      scorer.score(peakAt(400, 300, (i * 60) / bpm), setupWith({ bpm }));
    const tempos = Array.from({ length: 20 }, (_, i) => throwAt(i));
    expect(tempos[0]?.tempo).toBeNull(); // too few throws to tell
    expect(tempos.at(-1)?.tempo).toBe('onTempo');
    expect(tempos.flatMap((t) => t?.popups.map((p) => p.kind) ?? [])).toContain('groove');
    expect(scorer.summary.totalScore).toBe(20 * 100 + 100);
    const lastSec = (19 * 60) / bpm;
    expect(scorer.tempoLost(lastSec + dropSec - 0.1)).toBe(false);
    expect(scorer.tempoLost(lastSec + dropSec + 0.01)).toBe(true);
    expect(scorer.score(peakAt(400, 300, lastSec + 0.3), setupWith())?.tempo).toBeNull(); // off
  });

  /** Throws 45 px right of both targets for longer than the correction waits, a frame each. */
  function throwOffCenter(scorer: RoundScorer): number {
    let tSec = 0;
    for (let i = 0; tSec < windowSec + 1; i++) {
      tSec = i * 0.5;
      scorer.frame(tSec, false);
      scorer.score(peakAt(i % 2 === 0 ? 445 : 845, 300, tSec), setupWith());
    }
    return tSec;
  }
  const targets = (shifts: [number, number][]) => ({
    circles: pair,
    shift: (dxPx: number, dyPx: number) => {
      shifts.push([dxPx, dyPx]);
      return { dxPx, dyPx };
    },
  });

  it('moves the targets to the throws once, and scores those throws again', () => {
    const { scorer, logged } = start(true);
    const nowSec = throwOffCenter(scorer);
    expect(scorer.summary.meanScore).toBeCloseTo(10);
    const shifts: [number, number][] = [];
    expect(scorer.autoCorrect(nowSec, targets(shifts))).toEqual({ dxPx: 45, dyPx: 0 });
    expect(scorer.summary.meanScore).toBe(100);
    expect(scorer.throws.every((t) => t.score === 100)).toBe(true);
    expect(scorer.peakCounts.hit).toBe(scorer.throws.length);
    const peaks = logged().filter((r) => r.k === 'p');
    expect(peaks.every((r) => r.d === 0)).toBe(true);
    expect(logged().at(-1)).toMatchObject({ what: 'targets auto-corrected by 45, 0 px' });
    expect(scorer.autoCorrect(nowSec + 10, targets(shifts))).toBeNull();
    expect(shifts).toHaveLength(1);
  });

  it('leaves the targets alone when switched off, or stopped by hand', () => {
    const shifts: [number, number][] = [];
    const off = start(false).scorer;
    expect(off.autoCorrect(throwOffCenter(off), targets(shifts))).toBeNull();
    const stopped = start(true).scorer;
    const nowSec = throwOffCenter(stopped);
    stopped.stopAutoCorrect();
    expect(stopped.autoCorrect(nowSec, targets(shifts))).toBeNull();
    expect(shifts).toEqual([]);
  });
});
