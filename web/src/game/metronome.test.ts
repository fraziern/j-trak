import { describe, expect, it } from 'vitest';
import {
  beatPulse,
  bpmFromApexes,
  clampBpm,
  classifyTempo,
  defaultBpm,
  maxBpm,
  metronomeMetrics,
  minBpm,
  rollingTempo,
  throwRateCeilingBpm,
} from './metronome';

const evenThrows = (bpm: number, n: number, startSec = 0): number[] =>
  Array.from({ length: n }, (_, i) => startSec + (i * 60) / bpm);

describe('clampBpm', () => {
  it('keeps the range and rounds', () => {
    expect(clampBpm(10)).toBe(minBpm);
    expect(clampBpm(999)).toBe(maxBpm);
    expect(clampBpm(120.4)).toBe(120);
    expect(clampBpm(NaN)).toBe(defaultBpm);
  });
});

describe('rollingTempo', () => {
  it('is null with too few throws', () => {
    expect(rollingTempo(evenThrows(120, 6))).toBeNull();
  });
  it('reads the BPM of even throws', () => {
    const t = rollingTempo(evenThrows(150, 12));
    expect(t?.bpm).toBeCloseTo(150, 5);
    expect(t?.variation).toBeCloseTo(0, 5);
  });
  it('merges throws closer than a beat', () => {
    const times = evenThrows(120, 10).flatMap((t) => [t, t + 0.04]);
    expect(rollingTempo(times)?.bpm).toBeCloseTo(120, 5);
  });
  it('is null while a pause is in the window, and recovers after', () => {
    const times = [...evenThrows(120, 8), 20, ...evenThrows(120, 8, 20.5)];
    expect(rollingTempo(times.slice(0, 10))).toBeNull();
    expect(rollingTempo(times)?.bpm).toBeCloseTo(120, 0);
  });
});

describe('classifyTempo', () => {
  it('is on tempo near the metronome, even if the phase is arbitrary', () => {
    expect(classifyTempo(rollingTempo(evenThrows(122, 12, 0.337)), 120)).toBe('onTempo');
  });
  it('is fast or slow a little further out', () => {
    expect(classifyTempo(rollingTempo(evenThrows(132, 12)), 120)).toBe('fast');
    expect(classifyTempo(rollingTempo(evenThrows(108, 12)), 120)).toBe('slow');
  });
  it('is neither when far off or unknown', () => {
    expect(classifyTempo(rollingTempo(evenThrows(200, 12)), 120)).toBeNull();
    expect(classifyTempo(null, 120)).toBeNull();
  });
  it('needs steady gaps for on tempo', () => {
    // Right on average (120 BPM) but alternating 0.3 s and 0.7 s.
    const times: number[] = [0];
    for (let i = 0; i < 12; i++) times.push((times[i] ?? 0) + (i % 2 === 0 ? 0.3 : 0.7));
    expect(classifyTempo(rollingTempo(times), 120)).toBeNull();
  });
});

describe('bpmFromApexes', () => {
  it('is null with fewer than 4 apexes', () => {
    expect(bpmFromApexes([0, 0.5, 1])).toBeNull();
  });
  it('takes the median interval, ignoring an outlier and jitter', () => {
    const times = [0, 0.51, 1.0, 1.49, 3.5, 4.0, 4.51];
    expect(bpmFromApexes(times)).toBeGreaterThanOrEqual(119);
    expect(bpmFromApexes(times)).toBeLessThanOrEqual(121);
  });
  it('halves a rate over the maximum', () => {
    expect(bpmFromApexes(evenThrows(400, 8))).toBe(200);
  });
  it('gives more balls more room before it halves', () => {
    expect(throwRateCeilingBpm()).toBe(300);
    expect(throwRateCeilingBpm(4)).toBe(360);
    expect(throwRateCeilingBpm(5)).toBe(420);
    expect(bpmFromApexes(evenThrows(330, 8), 3)).toBe(165);
    expect(bpmFromApexes(evenThrows(330, 8), 4)).toBe(330);
    expect(bpmFromApexes(evenThrows(400, 8), 5)).toBe(400);
    expect(bpmFromApexes(evenThrows(500, 8), 5)).toBe(250);
  });
});

describe('metronomeMetrics', () => {
  it('scores a round thrown at the metronome tempo', () => {
    const m = metronomeMetrics(evenThrows(120, 30), 120);
    expect(m.averageBpm).toBeCloseTo(120, 5);
    expect(m.errorPct).toBeCloseTo(0, 5);
    expect(m.onTempo).toBe(24);
    expect(m.onTempoShare).toBeCloseTo(24 / 30, 5);
  });
  it('shows a slow round as negative error and slow throws', () => {
    const m = metronomeMetrics(evenThrows(108, 30), 120);
    expect(m.errorPct).toBeCloseTo(-10, 5);
    expect(m.slow).toBe(24);
    expect(m.onTempo).toBe(0);
  });
  it('handles an empty round', () => {
    const m = metronomeMetrics([], 120);
    expect(m.averageBpm).toBeNull();
    expect(m.onTempoShare).toBeNull();
  });
});

describe('beatPulse', () => {
  it('peaks at the tick, eases out and ends', () => {
    expect(beatPulse(0)).toBe(1);
    expect(beatPulse(0.075)).toBeGreaterThan(0);
    expect(beatPulse(0.075)).toBeLessThan(beatPulse(0.02));
    expect(beatPulse(0.15)).toBe(0);
    expect(beatPulse(-0.01)).toBe(0);
  });
});
