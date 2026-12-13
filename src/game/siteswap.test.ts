import { describe, expect, it } from 'vitest';
import { siteswapBalls } from './siteswap';

describe('siteswapBalls', () => {
  it.each([
    ['3', 3],
    ['552', 4],
    [' 5 5 2 ', 4],
    ['441', 3],
    ['51', 3],
    ['744', 5],
    ['97531', 5],
    ['[54]24', 5],
    ['(4,4)', 4],
    ['(4X, 2x)', 3],
    ['(4,2x)*', 3],
    ['(6x,4)*', 5],
  ])('counts the balls of %s', (text, balls) => {
    expect(siteswapBalls(text)).toBe(balls);
  });

  it.each(['', '0', 'Mills Mess', 'box', '552 drill', '43', '543', '(3,4)', '(4,4', '4,4'])(
    'takes %j as no siteswap',
    (text) => {
      expect(siteswapBalls(text)).toBeNull();
    },
  );
});
