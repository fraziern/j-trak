/**
 * What is kept of a round that just ended: its record for Round history (SPEC 5.6, 8.2) and the
 * detail its dashboard shows (SPEC 5.8, 8.3). Pure.
 */
import { parsePattern } from './history';
import { analyzeRound } from './roundAnalysis';
import type { RoundDetail, StoredRound } from './roundDetail';
import { siteswapBalls } from './siteswap';

export interface FinishedRound extends Omit<RoundDetail, 'endSec' | 'metronomeBpm'> {
  /** Wall clock; labels the record only, no physics uses it. */
  endedAtMs: number;
  /** How long it ran, and the length it was set to (0 for an untimed run). */
  durationSec: number;
  plannedSec: number;
  /** Seconds of footage it covered when it ended; the last throws may be a little later. */
  footageSec: number;
  /** The metronome's BPM, 0 for a round without it. */
  bpm: number;
  /** The Pattern field, as typed. */
  patternText: string;
  /** The ball count read from the ball colors. */
  ballsSeen: number;
}

export function storedRound(round: FinishedRound): StoredRound & { detail: RoundDetail } {
  const { endedAtMs, durationSec, plannedSec, footageSec, bpm, patternText, ballsSeen, ...shown } =
    round;
  const { summary, throws } = shown;
  const pattern = parsePattern(patternText);
  const endSec = Math.max(1, footageSec, ...throws.map((t) => t.tSec));
  return {
    record: {
      endedAtMs,
      durationSec,
      plannedSec,
      points: summary.totalScore,
      hits: summary.hits,
      throws: summary.scored,
      bestStreak: summary.bestStreak,
      // A siteswap is certain; the colors can be misread.
      balls: siteswapBalls(pattern) ?? ballsSeen,
      ...(pattern === '' ? {} : { pattern }),
      analysis: analyzeRound(throws, endSec),
      ...(bpm > 0
        ? {
            metronome: {
              bpm,
              onTempo: summary.onTempo,
              fast: summary.fast,
              slow: summary.slow,
            },
          }
        : {}),
    },
    detail: { ...shown, endSec, ...(bpm > 0 ? { metronomeBpm: bpm } : {}) },
  };
}
