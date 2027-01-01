/**
 * Writes `shared/golden/history-view.json` (and the rounds alone, `history-records.json`): the history screen as the web app's own code renders it
 * (`renderHistory`, read back from the DOM) for made-up rounds: the filter choices, the KPI tiles, each chart's
 * legend, range and points, and the table's cells (without the locale-dependent date). The Kotlin tests build the
 * same from the same records and compare (Android SPEC N7 slice 5). Run: `npx vite-node tools/exportHistoryViewGolden.ts`.
 */
import { writeFileSync } from 'node:fs';
import { Window } from 'happy-dom';
import type { RoundAnalysis, RoundRecord } from '../src/game/history';
import { serializeHistory } from '../src/game/history';
import { renderHistory } from '../src/ui/historyView';

const window = new Window();
Object.assign(globalThis, { document: window.document });

function lcg(seed: number): () => number {
  let s = seed;
  return () => {
    s = (s * 1664525 + 1013904223) % 4294967296;
    return s / 4294967296;
  };
}

const round3 = (v: number): number => Math.round(v * 1000) / 1000;

function makeRecords(): RoundRecord[] {
  const next = lcg(42);
  const out: RoundRecord[] = [];
  const lengths = [60, 60, 30, 0, 60, 120];
  const patterns = ['3', '3', '441', '4', undefined, '531'];
  for (let i = 0; i < 40; i++) {
    const planned = lengths[i % lengths.length] ?? 60;
    const throws = i % 13 === 5 ? 0 : 20 + Math.floor(next() * 60);
    const hits = Math.floor(throws * (0.3 + next() * 0.6));
    const record: RoundRecord = {
      endedAtMs: 1_700_000_000_000 + i * 3_600_000,
      durationSec: planned === 0 ? 47.4 + i : planned,
      plannedSec: planned,
      points: hits * 40 + Math.floor(next() * 300),
      hits,
      throws,
      bestStreak: Math.min(hits, 2 + Math.floor(next() * 12)),
    };
    const pattern = patterns[i % patterns.length];
    if (i % 7 !== 3) record.balls = 3 + (i % 3 === 0 ? 1 : 0);
    if (pattern !== undefined) record.pattern = pattern;
    // The oldest rounds are from before the analysis; one has gaps.
    if (i >= 6 && throws > 0) {
      const a: RoundAnalysis = {
        spreadTargetRadii: round3(0.5 + next()),
        spreadOwnRadii: round3(0.3 + next() * 0.6),
        heightSdRadii: round3(0.2 + next() * 0.4),
        widthSdRadii: round3(0.2 + next() * 0.4),
        drops: Math.floor(next() * 5),
        dropsPerMin: i % 9 === 0 ? null : round3(next() * 4),
        longestRun: 5 + Math.floor(next() * 40),
        meanRun: round3(4 + next() * 20),
        bpm: round3(100 + next() * 60),
        bpmSdPct: round3(5 + next() * 20),
        activeFrac: round3(0.6 + next() * 0.4),
        accuracyChange: round3((next() - 0.6) * 0.3),
        spreadChange: round3((next() - 0.4) * 0.3),
      };
      record.analysis = a;
    }
    if (i % 4 === 1 && throws > 0)
      record.metronome = { bpm: 120, onTempo: Math.floor(throws * 0.6), fast: 3, slow: 2 };
    out.push(record);
  }
  return out;
}

const text = (n: Element | null | undefined): string => n?.textContent ?? '';

/** What the screen shows for the records and a filter (the filter is the first click of each choice). */
function view(records: RoundRecord[], click: { group: string; button: string }[]) {
  const root = document.createElement('div');
  renderHistory(root, records);
  // Apply the clicks in order, as the player would.
  for (const c of click) {
    const group = [...root.querySelectorAll('.history-choice')].find(
      (g) => g.getAttribute('aria-label') === c.group,
    );
    const button = [...(group?.querySelectorAll('button') ?? [])].find((b) => text(b) === c.button);
    (button as unknown as HTMLElement | undefined)?.click();
  }
  return {
    click,
    choices: [...root.querySelectorAll('.history-choice')].map((g) => ({
      title: g.getAttribute('aria-label'),
      buttons: [...g.querySelectorAll('button')].map((b) => ({
        text: text(b),
        enabled: !b.hasAttribute('disabled'),
        pressed: b.getAttribute('aria-pressed') === 'true',
      })),
    })),
    kpis: [...root.querySelectorAll('.history-kpi')].map((k) => ({
      value: text(k.querySelector('.history-kpi-value')),
      label: text(k.querySelector('.history-kpi-label')),
      note:
        k.querySelector('.history-kpi-note') === null
          ? null
          : text(k.querySelector('.history-kpi-note')),
    })),
    charts: [...root.querySelectorAll('.history-figure')].map((f) => ({
      title: text(f.querySelector('strong')),
      none: f.querySelector('.history-none') !== null,
      keys: [...f.querySelectorAll('.history-key')].map(text),
      range: text(f.querySelector('.history-legend .muted')),
      hasZeroLine: f.querySelector('.history-zero') !== null,
      lines: [...f.querySelectorAll('polyline')].map((p) => p.getAttribute('points')),
      dots: [...f.querySelectorAll('circle:not(.history-hit)')].map((c) => [
        c.getAttribute('class'),
        c.getAttribute('data-round'),
        c.getAttribute('cx'),
        c.getAttribute('cy'),
      ]),
    })),
    rows: [...root.querySelectorAll('.history-table tbody tr')].map((tr) =>
      [...tr.children].slice(1, -1).map(text),
    ),
    more: text([...root.children].filter((c) => c.tagName === 'BUTTON').at(-1)),
    older: text([...root.querySelectorAll('p.muted')].at(-1) ?? null),
  };
}

const records = makeRecords();
const views = [
  view(records, []),
  view(records, [{ group: 'Length', button: '1:00' }]),
  view(records, [
    { group: 'Balls', button: '3' },
    { group: 'Pattern', button: '3' },
  ]),
  view(records, [
    { group: 'Pattern', button: '531' },
    { group: 'Length', button: '0:30' },
  ]),
  view(records.slice(0, 4), []),
  view(records.slice(0, 2), []),
];

writeFileSync(
  new URL('../../shared/golden/history-view.json', import.meta.url),
  JSON.stringify({ history: serializeHistory(records), views }) + '\n',
);
// The same rounds as a plain history file, for tests that only need the records.
writeFileSync(
  new URL('../../shared/golden/history-records.json', import.meta.url),
  serializeHistory(records) + '\n',
);
