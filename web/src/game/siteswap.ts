/**
 * The ball count of a siteswap (SPEC 8.4), so entering one as the pattern can set Balls. Vanilla
 * ("552"), multiplex ("[54]24") and synchronous ("(4,2x)*") notation, throws 0-9 only: letters for
 * higher throws are left out so that a pattern's name is never read as a siteswap. Pure.
 */

/** The most balls a round records. */
export const maxSiteswapBalls = 9;

/** One throw, between two slots of the period: a beat, or in sync notation a beat and a hand. */
interface Throw {
  from: number;
  to: number;
  value: number;
}

/**
 * Valid when every slot receives as many balls as it throws; the average throw value per beat is
 * then the ball count.
 */
function ballsOf(throws: readonly Throw[], beats: number): number | null {
  const owed = new Map<number, number>();
  for (const t of throws) {
    owed.set(t.from, (owed.get(t.from) ?? 0) + 1);
    owed.set(t.to, (owed.get(t.to) ?? 0) - 1);
  }
  if ([...owed.values()].some((n) => n !== 0)) return null;
  const balls = throws.reduce((sum, t) => sum + t.value, 0) / beats;
  return Number.isInteger(balls) && balls >= 1 && balls <= maxSiteswapBalls ? balls : null;
}

function asyncBalls(text: string): number | null {
  if (!/^(\d|\[\d+\])+$/.test(text)) return null;
  const beats = text.match(/\d|\[\d+\]/g) ?? [];
  const throws = beats.flatMap((beat, from) =>
    (beat.match(/\d/g) ?? []).map((d) => {
      const value = Number(d);
      return { from, to: (from + value) % beats.length, value };
    }),
  );
  return ballsOf(throws, beats.length);
}

function syncBalls(text: string): number | null {
  const hand = String.raw`(\dx?|\[(?:\dx?)+\])`;
  const pair = String.raw`\(${hand},${hand}\)`;
  if (!new RegExp(String.raw`^(${pair})+\*?$`).test(text)) return null;
  let pairs = [...text.matchAll(new RegExp(pair, 'g'))].map((m) => [m[1] ?? '', m[2] ?? '']);
  // "*" repeats the whole sequence with the hands swapped.
  if (text.endsWith('*')) pairs = [...pairs, ...pairs.map(([l = '', r = '']) => [r, l])];
  const throws: Throw[] = [];
  for (const [beat, hands] of pairs.entries()) {
    for (const [side, group] of hands.entries()) {
      for (const [, digit, cross] of group.matchAll(/(\d)(x?)/g)) {
        const value = Number(digit);
        if (value % 2 !== 0) return null; // both hands throw together, every second beat
        const toBeat = (beat + value / 2) % pairs.length;
        const toSide = cross === 'x' ? 1 - side : side;
        throws.push({ from: 2 * beat + side, to: 2 * toBeat + toSide, value });
      }
    }
  }
  return ballsOf(throws, 2 * pairs.length);
}

/** How many balls the siteswap takes, or null when the text is not a valid one. */
export function siteswapBalls(text: string): number | null {
  const s = text.replace(/\s+/g, '').toLowerCase();
  if (s === '') return null;
  return s.startsWith('(') ? syncBalls(s) : asyncBalls(s);
}
