/**
 * Writes `shared/golden/dashboard-metrics.json`: the dashboard's numbers as the web app's own code renders them
 * (`renderMetrics`, read back from the DOM) and its time-series charts (`offsetCharts`, `tempoChart`) for three
 * made-up rounds. The Kotlin tests build the same blocks from the
 * same input and compare every cell (Android SPEC N7 slice 3). Run: `npx vite-node tools/exportDashboardGolden.ts`.
 */
import { writeFileSync } from 'node:fs';
import { Window } from 'happy-dom';
import type { RoundRecord } from '../src/game/history';
import type { RoundThrow } from '../src/game/roundLog';
import { previousRounds, tempoOf } from '../src/game/roundMetrics';
import type { ScoreMode, SideSummary, StatsSummary } from '../src/game/stats';
import { dropPeriods } from '../src/game/drop';
import { renderMetrics } from '../src/ui/dashboard/metricsView';
import { offsetCharts, tempoChart } from '../src/ui/dashboard/seriesView';
import { screenSide } from '../src/ui/statsPanel';

const window = new Window();
Object.assign(globalThis, { document: window.document });

/** A small deterministic generator, so the golden file does not change between runs. */
function lcg(seed: number): () => number {
  let s = seed;
  return () => {
    s = (s * 1664525 + 1013904223) % 4294967296;
    return s / 4294967296;
  };
}

function makeThrows(count: number, endSec: number, seed: number): RoundThrow[] {
  const next = lcg(seed);
  const out: RoundThrow[] = [];
  for (let i = 0; i < count; i++) {
    // A pause around 40% of the round, so there is a drop to count.
    const t = ((i + 0.5) / count) * endSec * (i > count * 0.4 ? 1 : 0.9);
    const side = i % 2 === 0 ? 'left' : 'right';
    const up = (next() - 0.5) * 1.6;
    const out_ = (next() - 0.5) * 1.2;
    const dist = Math.hypot(up, out_);
    const hit = dist < 0.7;
    out.push({
      tSec: Math.round(t * 1000) / 1000,
      segment: 0,
      side,
      hit,
      score: hit ? Math.round(100 * (1 - dist / 0.7)) : 0,
      xPx: 300 + next() * 600,
      yPx: 150 + next() * 200,
      upRadii: Math.round(up * 1000) / 1000,
      outRadii: Math.round(out_ * 1000) / 1000,
    });
  }
  return out;
}

function side(throws: RoundThrow[], s: 'left' | 'right'): SideSummary {
  const own = throws.filter((t) => t.side === s);
  const hits = own.filter((t) => t.hit).length;
  return {
    scored: own.length,
    hits,
    score: own.reduce((a, t) => a + t.score, 0),
    accuracy: own.length > 0 ? hits / own.length : null,
  };
}

function summaryOf(throws: RoundThrow[], tempo: boolean): StatsSummary {
  const ordered = [...throws].sort((a, b) => a.tSec - b.tSec);
  let streak = 0;
  let best = 0;
  for (const t of ordered) {
    streak = t.hit ? streak + 1 : 0;
    best = Math.max(best, streak);
  }
  const hits = throws.filter((t) => t.hit).length;
  const total = throws.reduce((a, t) => a + t.score, 0);
  return {
    scored: throws.length,
    hits,
    misses: throws.length - hits,
    accuracy: throws.length > 0 ? hits / throws.length : null,
    meanScore: throws.length > 0 ? total / throws.length : null,
    totalScore: total,
    streak,
    bestStreak: best,
    left: side(throws, 'left'),
    right: side(throws, 'right'),
    heightStdPx: null,
    heightBiasPx: null,
    onTempo: tempo ? Math.round(throws.length * 0.6) : 0,
    fast: tempo ? Math.round(throws.length * 0.15) : 0,
    slow: tempo ? Math.round(throws.length * 0.1) : 0,
  };
}

const earlierRound = (i: number, planned: number, points: number): RoundRecord => ({
  endedAtMs: 1_700_000_000_000 + i * 100_000,
  durationSec: planned,
  plannedSec: planned,
  points,
  hits: 20 + i,
  throws: 40,
  bestStreak: 6 + i,
});

interface Case {
  name: string;
  throws: RoundThrow[];
  endSec: number;
  durationSec: number;
  plannedSec: number;
  mode: ScoreMode;
  mirrored: boolean;
  earlier: RoundRecord[];
  metronomeBpm?: number;
}

const cases: Case[] = [
  {
    name: 'timed, mirrored, with earlier rounds',
    throws: makeThrows(44, 60, 7),
    endSec: 60,
    durationSec: 60,
    plannedSec: 60,
    mode: 'points',
    mirrored: true,
    earlier: [earlierRound(1, 60, 1800), earlierRound(2, 60, 2100), earlierRound(3, 30, 900)],
  },
  {
    name: 'untimed, hits, with the metronome',
    throws: makeThrows(31, 47.4, 11),
    endSec: 47.4,
    durationSec: 47.6,
    plannedSec: 0,
    mode: 'hits',
    mirrored: false,
    earlier: [],
    metronomeBpm: 118.5,
  },
  {
    name: 'no throws',
    throws: [],
    endSec: 1,
    durationSec: 12,
    plannedSec: 30,
    mode: 'points',
    mirrored: false,
    earlier: [earlierRound(1, 30, 700)],
  },
];

const text = (n: Element | null | undefined): string => n?.textContent ?? '';

function blocksOf(root: Element): unknown[] {
  return [...root.querySelectorAll('.dash-block')].map((block) => ({
    title: text(block.querySelector('h3')),
    parts: [...block.children]
      .filter((c) => c.tagName !== 'H3')
      .map((c) => {
        if (c.tagName === 'TABLE') {
          const head = [...(c.querySelector('thead tr')?.children ?? [])].map(text);
          const rows = [...c.querySelectorAll('tbody tr')].map((tr) => [...tr.children].map(text));
          return { kind: 'table', head, rows };
        }
        if (c.classList.contains('dash-headline')) {
          return { kind: 'stats', items: [...c.querySelectorAll('.dash-stat')].map(text) };
        }
        return { kind: 'line', text: text(c), note: c.classList.contains('dash-note') };
      }),
  }));
}

const out = cases.map((c) => {
  const summary = summaryOf(c.throws, c.metronomeBpm !== undefined);
  const endSec = Math.max(1, c.endSec, ...c.throws.map((t) => t.tSec));
  const root = document.createElement('div');
  renderMetrics(root, {
    throws: c.throws,
    endSec,
    durationSec: c.durationSec,
    summary,
    mode: c.mode,
    mirrored: c.mirrored,
    sides: [screenSide('left', c.mirrored), screenSide('right', c.mirrored)],
    previous: previousRounds(c.earlier, c.plannedSec, c.durationSec),
    tempo: tempoOf(c.throws),
    ...(c.metronomeBpm === undefined ? {} : { metronomeBpm: c.metronomeBpm }),
  });
  const sides = [screenSide('left', c.mirrored), screenSide('right', c.mirrored)] as const;
  const seriesData = {
    throws: c.throws,
    endSec,
    tempo: tempoOf(c.throws),
    sides,
    ...(c.metronomeBpm === undefined ? {} : { metronomeBpm: c.metronomeBpm }),
  };
  const drops = dropPeriods(
    c.throws.map((t) => t.tSec),
    endSec,
  );
  return {
    name: c.name,
    charts: {
      direction: offsetCharts(seriesData, drops, 'direction'),
      side: offsetCharts(seriesData, drops, 'side'),
      tempo: tempoChart(seriesData),
    },
    input: {
      throws: c.throws,
      endSec: c.endSec,
      durationSec: c.durationSec,
      plannedSec: c.plannedSec,
      mode: c.mode,
      mirrored: c.mirrored,
      summary,
      earlier: c.earlier,
      ...(c.metronomeBpm === undefined ? {} : { metronomeBpm: c.metronomeBpm }),
    },
    blocks: blocksOf(root),
  };
});

writeFileSync(
  new URL('../../shared/golden/dashboard-metrics.json', import.meta.url),
  JSON.stringify({ cases: out }) + '\n',
);
