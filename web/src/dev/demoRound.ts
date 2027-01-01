/**
 * Dev only (`?demodash`): a made-up finished round for looking at the dashboard without juggling
 * one. A cascade throws about 2.4 apexes a second, alternating sides, with a slow drift, noise and
 * one drop. Not shipped: `main.ts` imports it only under `import.meta.env.DEV`.
 */
import type { Side } from '../game/hits';
import type { RoundRecord } from '../game/history';
import type { RoundThrow } from '../game/roundLog';
import type { Arc } from '../game/throwArcs';
import { emptyStats, summarize, type StatsSummary } from '../game/stats';
import type { Peak } from '../track/peakDetector';
import type { DashboardData } from '../ui/dashboard/dashboardView';

/** A small deterministic generator, so the demo is the same every time. */
function rng(seed: number): () => number {
  let s = seed;
  return () => {
    s = (s * 1664525 + 1013904223) % 4294967296;
    return s / 4294967296;
  };
}

export function demoRound(mirrored: boolean): DashboardData {
  const rand = rng(7);
  const noise = (): number => (rand() + rand() + rand() - 1.5) * 0.8;
  const throws: RoundThrow[] = [];
  const durationSec = 60;
  let side: Side = 'left';
  for (let t = 1; t < durationSec; t += 0.42 + rand() * 0.1) {
    if (t > 31 && t < 36) continue; // a drop
    const up = 0.3 * Math.sin(t / 9) + noise() * 0.7;
    const out = (side === 'left' ? 0.25 : -0.15) + 0.002 * t + noise() * 0.6;
    const dist = Math.hypot(up, out);
    const hit = dist <= 1;
    throws.push({
      tSec: t,
      segment: 0,
      side,
      hit,
      score: hit ? Math.round(100 * (1 - dist)) : 0,
      xPx: 0,
      yPx: 0,
      upRadii: up,
      outRadii: out,
    });
    side = side === 'left' ? 'right' : 'left';
  }
  const base = summarize(emptyStats());
  const hits = throws.filter((t) => t.hit).length;
  const sideSummary = (s: Side): StatsSummary['left'] => {
    const own = throws.filter((t) => t.side === s);
    const h = own.filter((t) => t.hit).length;
    return {
      scored: own.length,
      hits: h,
      score: own.reduce((a, t) => a + t.score, 0),
      accuracy: own.length > 0 ? h / own.length : null,
    };
  };
  let run = 0;
  let best = 0;
  for (const t of throws) {
    run = t.hit ? run + 1 : 0;
    best = Math.max(best, run);
  }
  const summary: StatsSummary = {
    ...base,
    scored: throws.length,
    hits,
    misses: throws.length - hits,
    accuracy: hits / throws.length,
    meanScore: throws.reduce((a, t) => a + t.score, 0) / throws.length,
    totalScore: throws.reduce((a, t) => a + t.score, 0),
    streak: run,
    bestStreak: best,
    left: sideSummary('left'),
    right: sideSummary('right'),
  };
  // The trails view: each throw is a parabola from a hand up to a peak near its target, so the
  // switch has something to show.
  const gPxPerS2 = 2400;
  const arcs: Arc[] = throws.map((t) => {
    const apexX = (t.side === 'left' ? 400 : 880) + noise() * 30;
    const apexY = 200 + noise() * 40;
    const halfSec = Math.sqrt((2 * (640 - apexY)) / gPxPerS2);
    const vx = t.side === 'left' ? 280 : -280;
    const points = Array.from({ length: 24 }, (_, k) => {
      const dt = -halfSec + (2 * halfSec * k) / 23;
      return { xPx: apexX + vx * dt, yPx: apexY + 0.5 * gPxPerS2 * dt * dt };
    });
    const peak: Peak = {
      trackId: 1,
      classId: 0,
      tSec: t.tSec,
      xPx: apexX,
      yPx: apexY,
      detectedSec: t.tSec,
      rmsPx: 1,
      samples: 10,
    };
    return {
      peak,
      direction: vx >= 0 ? 'ltr' : 'rtl',
      points,
      startSec: t.tSec - halfSec,
      endSec: t.tSec + halfSec,
    };
  });
  return {
    throws,
    arcs,
    endSec: durationSec,
    durationSec,
    plannedSec: durationSec,
    history: [],
    summary,
    mode: 'points',
    mirrored,
    targets: {
      left: { xPx: 400, yPx: 200, radiusPx: 60 },
      right: { xPx: 880, yPx: 200, radiusPx: 60 },
    },
    frame: { widthPx: 1280, heightPx: 720 },
    stillUrl: null,
  };
}

/** Dev only (`?demohistory`): 24 made-up rounds, improving with noise, to look at Round history. */
export function demoHistory(): RoundRecord[] {
  const day = 86_400_000;
  return Array.from({ length: 24 }, (_, i) => {
    const wobble = Math.sin(i * 2.3) * 0.5 + 0.5; // 0..1, repeatable
    const throws = 90 + i * 3 + Math.round(wobble * 12);
    const hits = Math.round(throws * (0.55 + i * 0.012 + wobble * 0.05));
    return {
      endedAtMs: Date.UTC(2026, 10, 10) + i * day * 1.3,
      durationSec: 60,
      plannedSec: i % 5 === 4 ? 120 : 60,
      points: hits * 8,
      hits,
      throws,
      balls: 3 + (i % 3),
      ...(i % 3 === 1 ? { pattern: i % 2 === 0 ? '552' : 'Fountain' } : {}),
      bestStreak: 6 + Math.round(i * 0.8 + wobble * 4),
      analysis: {
        spreadTargetRadii: 1.5 - i * 0.02 + wobble * 0.15,
        spreadOwnRadii: 0.9 - i * 0.015 + wobble * 0.1,
        heightSdRadii: 0.7 - i * 0.012 + wobble * 0.08,
        widthSdRadii: 0.55 - i * 0.01 + wobble * 0.06,
        drops: Math.max(0, 5 - Math.floor(i / 5)),
        dropsPerMin: Math.max(0, 5 - i * 0.15 + wobble),
        longestRun: 15 + i * 2 + Math.round(wobble * 8),
        meanRun: 10 + i * 1.2,
        bpm: 150 + i * 0.8 + wobble * 6,
        bpmSdPct: 14 - i * 0.2 + wobble * 2,
        activeFrac: Math.min(1, 0.8 + i * 0.007),
        accuracyChange: i < 3 ? null : -0.12 + i * 0.004 + wobble * 0.04,
        spreadChange: i < 3 ? null : 0.2 - i * 0.006 + wobble * 0.05,
      },
    };
  });
}
