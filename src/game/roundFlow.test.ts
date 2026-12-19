import { describe, expect, it } from 'vitest';
import { defaultCountdownSec } from './practice';
import { RoundFlow } from './roundFlow';
import { sniperMinScale } from './roundMode';

const startMs = defaultCountdownSec * 1000;
const playing = { paused: false, sniper: false, footageSec: 0 };

/** A round of `plannedSec` that began at `startMs`, after its countdown. */
function running(plannedSec: number): RoundFlow {
  const round = new RoundFlow();
  round.start(0);
  expect(round.tickStart(startMs)?.finished).toBe(true);
  round.begin(startMs, plannedSec);
  return round;
}

describe('RoundFlow', () => {
  it('counts down to the start', () => {
    const round = new RoundFlow();
    expect(round.phase).toBe('idle');
    round.start(0);
    expect(round.phase).toBe('starting');
    expect(round.tickStart(100)).toEqual({ secondsLeft: 5, changed: true, finished: false });
    expect(round.startSecondsLeft).toBe(5);
    expect(round.tickStart(200)?.changed).toBe(false);
    expect(round.tickStart(startMs)?.finished).toBe(true);
    expect(round.startSecondsLeft).toBe(0);
  });

  it('can be canceled while starting, but not by what cancels a round', () => {
    const round = new RoundFlow();
    round.start(0);
    round.tickStart(100);
    round.cancel();
    expect(round.phase).toBe('starting');
    round.cancelStart();
    expect(round.phase).toBe('idle');
    expect(round.startSecondsLeft).toBe(0);
    expect(round.tickStart(200)).toBeNull();
  });

  it('runs a timed round down and ends it by itself', () => {
    const round = running(30);
    expect(round.phase).toBe('running');
    expect(round.tick(startMs, playing)).toMatchObject({ timed: true, secondsLeft: 30 });
    expect(round.tick(startMs + 29_500, playing)).toMatchObject({ secondsLeft: 1 });
    const last = round.tick(startMs + 30_040, { ...playing, footageSec: 29.9 });
    expect(last).toMatchObject({ timed: true, finished: true });
    expect(round.phase).toBe('ending');
    expect([round.plannedSec, round.durationSec, round.footageSec]).toEqual([30, 30, 29.9]);
    expect(round.tick(startMs + 30_100, playing)).toBeNull();
    round.close();
    expect(round.phase).toBe('over');
    round.cancel();
    expect(round.phase).toBe('idle');
  });

  it('runs an untimed round up until it is ended', () => {
    const round = running(0);
    expect(round.tick(startMs + 90_500, playing)).toEqual({ timed: false, elapsedSec: 90.5 });
    round.end(startMs + 91_000, 90);
    expect(round.phase).toBe('ending');
    expect([round.plannedSec, round.durationSec, round.footageSec]).toEqual([0, 91, 90]);
  });

  it('holds a timed round’s clock while the clip is paused', () => {
    const round = running(30);
    round.tick(startMs + 1000, playing);
    const paused = { ...playing, paused: true };
    for (let ms = 1100; ms <= 9000; ms += 100) round.tick(startMs + ms, paused);
    expect(round.tick(startMs + 9100, playing)).toMatchObject({ secondsLeft: 29 });
  });

  it('shrinks the targets late in a timed sniper round, and holds the size while it ends', () => {
    const sniper = { ...playing, sniper: true };
    const round = running(30);
    round.tick(startMs + 9000, sniper);
    expect(round.targetScale).toBe(1);
    round.tick(startMs + 20_000, sniper);
    expect(round.targetScale).toBeLessThan(1);
    expect(round.targetScale).toBeGreaterThan(sniperMinScale);
    round.updateTargetScale(startMs + 20_000, false); // another mode, mid-round
    expect(round.targetScale).toBe(1);
    round.tick(startMs + 30_000, sniper);
    expect(round.targetScale).toBe(sniperMinScale);
    round.updateTargetScale(startMs + 30_100, false);
    expect(round.targetScale).toBe(sniperMinScale); // the last throws are still being scored
    round.close();
    expect(round.targetScale).toBe(sniperMinScale);
    round.cancel();
    expect(round.targetScale).toBe(1);
  });

  it('never shrinks them in an untimed run', () => {
    const round = running(0);
    round.updateTargetScale(startMs + 60_000, true);
    expect(round.targetScale).toBe(1);
  });

  it('ignores an end, or a close, out of turn', () => {
    const round = new RoundFlow();
    round.end(0, 0);
    round.close();
    expect(round.phase).toBe('idle');
  });

  it('starts over from any phase', () => {
    const round = running(30);
    round.start(startMs + 5000);
    expect(round.phase).toBe('starting');
    expect(round.tickStart(startMs + 5100)).toMatchObject({ secondsLeft: 5, changed: true });
  });
});
