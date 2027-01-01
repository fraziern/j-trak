/**
 * Drops (SPEC 5.8, 5.9): a stretch without a scored throw. Pure: no DOM, no clock; seconds of
 * footage on the round timeline.
 */

/** This long without a scored throw is a drop. */
export const dropSec = 2;

export interface Period {
  fromSec: number;
  toSec: number;
}

/**
 * The drops of a round that ended at `endSec`: from a throw to the next one (or to the end) when
 * that is `dropSec` or more. The wait before the first throw is not one.
 */
export function dropPeriods(throwTimesSec: readonly number[], endSec: number): Period[] {
  const times = [...throwTimesSec].sort((a, b) => a - b);
  return times.flatMap((fromSec, i) => {
    const toSec = times[i + 1] ?? endSec;
    return toSec - fromSec >= dropSec ? [{ fromSec, toSec }] : [];
  });
}
