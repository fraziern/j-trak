/**
 * The kinds of round. Pure: no DOM, no clock.
 *
 * - basic: scoring only.
 * - beat: the metronome ticks while scoring and rewards a steady throw rate (SPEC 5.10).
 * - sniper: the targets shrink through the last seconds of a timed round (SPEC 5.12).
 */
export const roundModes = ['basic', 'beat', 'sniper'] as const;
export type RoundMode = (typeof roundModes)[number];

export const isRoundMode = (v: unknown): v is RoundMode => roundModes.some((m) => m === v);

/** The targets start shrinking this many seconds before the round ends. */
export const sniperShrinkSec = 20;
/** The share of their radius the targets have left when the clock reaches zero. */
export const sniperMinScale = 0.5;

/**
 * The targets' radius as a share of their set size, with `secondsLeft` on a sniper round's clock:
 * 1 until `sniperShrinkSec` are left, then falling evenly to `sniperMinScale` at zero.
 */
export function sniperScaleAt(secondsLeft: number): number {
  if (!(secondsLeft < sniperShrinkSec)) return 1;
  const gone = 1 - Math.max(0, secondsLeft) / sniperShrinkSec;
  return 1 - (1 - sniperMinScale) * gone;
}
