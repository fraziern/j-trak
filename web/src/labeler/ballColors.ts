import type { BallId } from './labels';

/** Box and text color per ball id; keep them apart on screen (blue/lightblue, white/unknown). */
export const ballColors: Readonly<Record<BallId, string>> = {
  red: '#ff4d4d',
  green: '#4dff6a',
  blue: '#4da3ff',
  unknown: '#9aa0a6',
  purple: '#c07dff',
  white: '#ffffff',
  lightblue: '#5ef2ff',
};

export function ballColor(ball: BallId): string {
  return ballColors[ball] ?? '#ffffff';
}
