import { describe, expect, it } from 'vitest';
import { ArcadeTracker, isGroove, isMilestone } from './arcade';

describe('milestones', () => {
  it('are 10, 25, 50, 100, then every 50', () => {
    expect([10, 25, 50, 100, 150, 200].every(isMilestone)).toBe(true);
    expect([0, 1, 9, 11, 75, 120, -50, 12.5].some(isMilestone)).toBe(false);
  });
  it('groove is at 10, then every 25', () => {
    expect([10, 35, 60].every(isGroove)).toBe(true);
    expect([1, 9, 11, 25].some(isGroove)).toBe(false);
  });
});

describe('ArcadeTracker', () => {
  it('shows nothing for a single on-tempo hit', () => {
    const t = new ArcadeTracker();
    expect(t.onThrow(true, 'onTempo')).toEqual([]);
  });
  it('counts tosses, including misses', () => {
    const t = new ArcadeTracker();
    let last: ReturnType<typeof t.onThrow> = [];
    for (let i = 0; i < 10; i++) last = t.onThrow(i % 2 === 0, null);
    expect(last).toEqual([{ kind: 'tosses', text: '10 TOSSES!', points: 0 }]);
  });
  it('calls out a hit streak only at multiples of 50', () => {
    const t = new ArcadeTracker();
    const said: string[] = [];
    for (let i = 0; i < 100; i++)
      said.push(
        ...t
          .onThrow(true, null)
          .filter((p) => p.kind === 'streak')
          .map((p) => p.text),
      );
    expect(said).toEqual(['50 IN A ROW! +100', '100 IN A ROW! +100']);
  });
  it('a miss restarts the streak count', () => {
    const t = new ArcadeTracker();
    for (let i = 0; i < 49; i++) t.onThrow(true, null);
    t.onThrow(false, null);
    for (let i = 0; i < 49; i++)
      expect(t.onThrow(true, null).some((p) => p.kind === 'streak')).toBe(false);
    expect(t.onThrow(true, null).some((p) => p.kind === 'streak')).toBe(true);
  });
  it('says in the groove after 10 on-tempo throws in a row, and a break restarts the count', () => {
    const t = new ArcadeTracker();
    for (let i = 0; i < 9; i++) t.onThrow(false, 'onTempo');
    t.onThrow(false, 'fast');
    for (let i = 0; i < 9; i++) t.onThrow(false, 'onTempo');
    expect(t.onThrow(false, 'onTempo').map((p) => p.kind)).toContain('groove');
  });
  it('starts over on reset', () => {
    const t = new ArcadeTracker();
    for (let i = 0; i < 9; i++) t.onThrow(true, null);
    t.reset();
    expect(t.onThrow(true, null)).toEqual([]);
  });
});

describe('bonus points', () => {
  it('are 100 for a groove or an in-a-row message and 0 for tosses', () => {
    const t = new ArcadeTracker();
    let points = 0;
    for (let i = 0; i < 50; i++) {
      const popups = t.onThrow(true, 'onTempo');
      points += popups.reduce((sum, p) => sum + p.points, 0);
    }
    // Groove at 10, 35 (and 60 is past 50); 50 in a row; the 10/25/50 tosses add nothing.
    expect(points).toBe(300);
  });
});
