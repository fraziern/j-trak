/**
 * The consistency and endurance numbers kept with each finished round (SPEC 8.2). Pure: no DOM,
 * no clock; built from the round's throws (`RoundThrow`) and the seconds of footage it covered.
 */
import { dropPeriods, dropSec } from './drop';
import type { RoundAnalysis } from './history';
import type { RoundThrow } from './roundLog';
import { firstAndLastThird, pooledSpreadParts, sampleSd, tempoOf } from './roundMetrics';

/** A third of a round needs this many throws before its accuracy or spread is compared. */
export const minThirdThrows = 3;

const mean = (values: readonly number[]): number | null =>
  values.length > 0 ? values.reduce((a, b) => a + b, 0) / values.length : null;

/** Throws in a row with no drop (a gap of `dropSec` or more) between them, oldest first. */
export function runLengths(throwTimesSec: readonly number[]): number[] {
  const times = [...throwTimesSec].sort((a, b) => a - b);
  const runs: number[] = [];
  let current = 0;
  times.forEach((t, i) => {
    const before = times[i - 1];
    if (before !== undefined && t - before >= dropSec) {
      runs.push(current);
      current = 0;
    }
    current++;
  });
  if (current > 0) runs.push(current);
  return runs;
}

export function analyzeRound(throws: readonly RoundThrow[], endSec: number): RoundAnalysis {
  const times = throws.map((t) => t.tSec);
  const runs = runLengths(times);
  const drops = dropPeriods(times, endSec);
  const droppedSec = drops.reduce((a, d) => a + (d.toSec - d.fromSec), 0);
  const firstSec = times.length > 0 ? Math.min(...times) : endSec;
  const liveSec = endSec - firstSec;
  const parts = pooledSpreadParts(throws);
  const tempo = tempoOf(throws);
  const gapMean = mean(tempo.gapsSec);
  const gapSd = sampleSd(tempo.gapsSec);
  const { first, last } = firstAndLastThird(throws, endSec);
  const compared = first.throws >= minThirdThrows && last.throws >= minThirdThrows;
  return {
    spreadTargetRadii:
      throws.length >= 2
        ? Math.sqrt(mean(throws.map((t) => t.upRadii ** 2 + t.outRadii ** 2)) ?? 0)
        : null,
    spreadOwnRadii: parts === null ? null : Math.hypot(parts.upRadii, parts.outRadii),
    heightSdRadii: parts?.upRadii ?? null,
    widthSdRadii: parts?.outRadii ?? null,
    drops: drops.length,
    // Over the whole round's time (the wait before the first throw included), unlike `activeFrac`.
    dropsPerMin: throws.length > 0 && endSec > 0 ? drops.length / (endSec / 60) : null,
    longestRun: runs.length > 0 ? Math.max(...runs) : 0,
    meanRun: mean(runs),
    bpm: tempo.averageBpm,
    bpmSdPct: gapMean !== null && gapMean > 0 && gapSd !== null ? (100 * gapSd) / gapMean : null,
    activeFrac: throws.length > 0 && liveSec > 0 ? Math.max(0, 1 - droppedSec / liveSec) : null,
    accuracyChange:
      compared && first.accuracy !== null && last.accuracy !== null
        ? last.accuracy - first.accuracy
        : null,
    spreadChange:
      compared && first.spreadRadii !== null && last.spreadRadii !== null
        ? last.spreadRadii - first.spreadRadii
        : null,
  };
}
