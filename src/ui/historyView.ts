import { formatClock } from '../game/drill';
import {
  accuracyOf,
  summarizeHistory,
  type RoundAnalysis,
  type RoundRecord,
} from '../game/history';

/** How many of the newest rounds the table shows. */
export const shownRounds = 30;
const chart = { widthPx: 320, heightPx: 64, padPx: 4 } as const;

/**
 * The points of each round as chart coordinates, oldest left. The vertical scale starts at 0 so the
 * line's height means something; with a single round it is a point in the middle.
 */
export function sparklinePoints(
  values: readonly number[],
  widthPx: number = chart.widthPx,
  heightPx: number = chart.heightPx,
  padPx: number = chart.padPx,
): [number, number][] {
  if (values.length === 0) return [];
  const top = Math.max(...values, 1);
  const innerW = widthPx - 2 * padPx;
  const innerH = heightPx - 2 * padPx;
  return values.map((v, i) => [
    padPx + (values.length === 1 ? innerW / 2 : (i / (values.length - 1)) * innerW),
    padPx + innerH * (1 - v / top),
  ]);
}

/** One line of a history chart: a value per round, oldest first; null where the round has none. */
export interface ChartLine {
  label: string;
  values: readonly (number | null)[];
  /** The line's CSS class (its color). */
  className: string;
}

/** The scale shared by a chart's lines. */
export interface ChartScale {
  lo: number;
  hi: number;
}

/**
 * The value range of the lines: from 0 when `fromZero` (so heights mean something), else the data's
 * own range, a little wider. Null without a value. A flat line gets a range around its value.
 */
export function chartScale(lines: readonly ChartLine[], fromZero: boolean): ChartScale | null {
  const all = lines.flatMap((l) => l.values.filter((v): v is number => v !== null));
  if (all.length === 0) return null;
  let lo = Math.min(...all);
  let hi = Math.max(...all);
  if (fromZero) lo = Math.min(0, lo);
  if (hi - lo < 1e-9) {
    hi = lo + 1;
    if (!fromZero) lo -= 1;
  } else if (!fromZero) {
    const pad = (hi - lo) * 0.1;
    lo -= pad;
    hi += pad;
  }
  return { lo, hi };
}

/**
 * The line's values as chart coordinates, one per round (null where it has no value). Rounds are
 * spread evenly left to right: a round's place is its order, not its date.
 */
export function linePoints(
  values: readonly (number | null)[],
  scale: ChartScale,
  widthPx: number = chart.widthPx,
  heightPx: number = chart.heightPx,
  padPx: number = chart.padPx,
): ([number, number] | null)[] {
  const innerW = widthPx - 2 * padPx;
  const innerH = heightPx - 2 * padPx;
  return values.map((v, i) =>
    v === null
      ? null
      : [
          padPx + (values.length === 1 ? innerW / 2 : (i / (values.length - 1)) * innerW),
          padPx + innerH * (1 - (v - scale.lo) / (scale.hi - scale.lo)),
        ],
  );
}

const pct = (a: number | null): string => (a === null ? '–' : `${String(Math.round(a * 100))}%`);
const signed = (n: number): string => `${n >= 0 ? '+' : '−'}${String(Math.round(Math.abs(n)))}`;
const fixed = (v: number | null | undefined, digits: number): string =>
  v === null || v === undefined ? '–' : v.toFixed(digits);

function el<K extends keyof HTMLElementTagNameMap>(
  tag: K,
  text?: string,
  className?: string,
): HTMLElementTagNameMap[K] {
  const node = document.createElement(tag);
  if (text !== undefined) node.textContent = text;
  if (className !== undefined) node.className = className;
  return node;
}

const svgNs = 'http://www.w3.org/2000/svg';
function svgNode<K extends keyof SVGElementTagNameMap>(
  tag: K,
  attrs: Record<string, string>,
): SVGElementTagNameMap[K] {
  const node = document.createElementNS(svgNs, tag);
  for (const [k, v] of Object.entries(attrs)) node.setAttribute(k, v);
  return node;
}

/** What a chart plots, from the round's record. */
interface ChartSpec {
  title: string;
  /** What one unit is, shown after the latest value. */
  unit: string;
  digits: number;
  fromZero: boolean;
  lines: { label: string; className: string; pick: (r: RoundRecord) => number | null }[];
  /** A line at 0 (for changes). */
  zeroLine?: boolean;
  hint: string;
}

const fromAnalysis =
  (key: keyof RoundAnalysis, scale = 1) =>
  (r: RoundRecord): number | null => {
    const v = r.analysis?.[key];
    return v === undefined || v === null ? null : v * scale;
  };

/** The charts, in the order shown. */
export const chartSpecs: readonly ChartSpec[] = [
  {
    title: 'Points',
    unit: '',
    digits: 0,
    fromZero: true,
    lines: [{ label: 'points', className: 'c1', pick: (r) => r.points }],
    hint: 'The round’s score. Compare rounds of the same length.',
  },
  {
    title: 'Accuracy',
    unit: '%',
    digits: 0,
    fromZero: true,
    lines: [{ label: 'hits', className: 'c1', pick: (r) => 100 * (accuracyOf(r) ?? NaN) }],
    hint: 'Share of scored throws that hit a target.',
  },
  {
    title: 'Spread of peaks',
    unit: ' radii',
    digits: 2,
    fromZero: true,
    lines: [
      { label: 'from the target', className: 'c1', pick: fromAnalysis('spreadTargetRadii') },
      { label: 'about their own center', className: 'c2', pick: fromAnalysis('spreadOwnRadii') },
    ],
    hint: 'Lower is better. “From the target” is the typical distance of a peak from its target’s center. “About their own center” ignores the targets: it is how tightly the peaks cluster, wherever they are.',
  },
  {
    title: 'Peak height and width spread',
    unit: ' radii',
    digits: 2,
    fromZero: true,
    lines: [
      { label: 'height', className: 'c1', pick: fromAnalysis('heightSdRadii') },
      { label: 'sideways', className: 'c2', pick: fromAnalysis('widthSdRadii') },
    ],
    hint: 'The two parts of the own-center spread. Lower is steadier.',
  },
  {
    title: 'Longest run without a drop',
    unit: ' throws',
    digits: 0,
    fromZero: true,
    lines: [
      { label: 'longest', className: 'c1', pick: fromAnalysis('longestRun') },
      { label: 'average', className: 'c2', pick: fromAnalysis('meanRun') },
    ],
    hint: 'Throws in a row before a drop (2 s without a throw).',
  },
  {
    title: 'Drops per minute',
    unit: ' /min',
    digits: 1,
    fromZero: true,
    lines: [{ label: 'drops', className: 'c1', pick: fromAnalysis('dropsPerMin') }],
    hint: 'Lower is better.',
  },
  {
    title: 'Time juggling',
    unit: '%',
    digits: 0,
    fromZero: true,
    lines: [{ label: 'not dropped', className: 'c1', pick: fromAnalysis('activeFrac', 100) }],
    hint: 'From the first throw to the end, the share not spent in a drop.',
  },
  {
    title: 'Throws',
    unit: '',
    digits: 0,
    fromZero: true,
    lines: [{ label: 'throws', className: 'c1', pick: (r) => r.throws }],
    hint: 'Scored throws in the round. Compare rounds of the same length.',
  },
  {
    title: 'Tempo',
    unit: ' BPM',
    digits: 0,
    fromZero: false,
    lines: [{ label: 'average', className: 'c1', pick: fromAnalysis('bpm') }],
    hint: 'Throws per minute, counting only the gaps between throws (drops and pauses left out).',
  },
  {
    title: 'Beat steadiness',
    unit: '%',
    digits: 0,
    fromZero: true,
    lines: [{ label: 'gap variation', className: 'c1', pick: fromAnalysis('bpmSdPct') }],
    hint: 'How much the gap between throws varies, as a percent of the usual gap. Lower is steadier.',
  },
  {
    title: 'Change from start to end of the round',
    unit: ' points',
    digits: 1,
    fromZero: false,
    zeroLine: true,
    lines: [
      {
        label: 'accuracy (last third − first)',
        className: 'c1',
        pick: fromAnalysis('accuracyChange', 100),
      },
    ],
    hint: 'Accuracy of the last third of the round minus the first third, in percentage points. Below 0 is fading.',
  },
  {
    title: 'Spread change over the round',
    unit: ' radii',
    digits: 2,
    fromZero: false,
    zeroLine: true,
    lines: [
      { label: 'spread (last third − first)', className: 'c1', pick: fromAnalysis('spreadChange') },
    ],
    hint: 'Own-center spread of the last third minus the first. Above 0 is getting looser as you tire.',
  },
];

function lineChart(spec: ChartSpec, records: readonly RoundRecord[]): HTMLElement {
  const lines: ChartLine[] = spec.lines.map((l) => ({
    label: l.label,
    className: l.className,
    values: records.map((r) => {
      const v = l.pick(r);
      return v === null || Number.isNaN(v) ? null : v;
    }),
  }));
  const box = el('figure', undefined, 'history-figure');
  const head = el('figcaption');
  head.append(el('strong', spec.title));
  head.title = spec.hint;
  const scale = chartScale(lines, spec.fromZero);
  box.append(head);
  if (scale === null) {
    box.append(el('p', 'No rounds with this yet.', 'muted history-none'));
    return box;
  }
  const svg = svgNode('svg', {
    viewBox: `0 0 ${String(chart.widthPx)} ${String(chart.heightPx)}`,
    class: 'history-chart',
    role: 'img',
    'aria-label': `${spec.title}, oldest round to newest. ${spec.hint}`,
  });
  if (spec.zeroLine === true && scale.lo < 0 && scale.hi > 0) {
    const y = linePoints([0], { ...scale }, chart.widthPx, chart.heightPx)[0]?.[1] ?? 0;
    svg.append(
      svgNode('line', {
        x1: '0',
        x2: String(chart.widthPx),
        y1: y.toFixed(1),
        y2: y.toFixed(1),
        class: 'history-zero',
      }),
    );
  }
  for (const line of lines) {
    const points = linePoints(line.values, scale);
    // A run of rounds with values is one polyline; a round without one breaks the line.
    let run: [number, number][] = [];
    const flush = (): void => {
      if (run.length > 1)
        svg.append(
          svgNode('polyline', {
            points: run.map(([x, y]) => `${x.toFixed(1)},${y.toFixed(1)}`).join(' '),
            class: line.className,
          }),
        );
      run = [];
    };
    points.forEach((p, i) => {
      if (p === null) {
        flush();
        return;
      }
      run.push(p);
      const dot = svgNode('circle', {
        cx: p[0].toFixed(1),
        cy: p[1].toFixed(1),
        r: '2.5',
        class: line.className,
        'data-round': String(i),
      });
      // A wider invisible circle on top, so a point is easy to roll over.
      const hit = svgNode('circle', {
        cx: p[0].toFixed(1),
        cy: p[1].toFixed(1),
        r: '8',
        class: 'history-hit',
        'data-round': String(i),
      });
      const tip = svgNode('title', {});
      tip.textContent = `${roundDate(records[i])}: ${fixed(line.values[i], spec.digits)}${spec.unit}`;
      hit.append(tip);
      svg.append(dot, hit);
    });
    flush();
  }
  box.append(svg);
  const legend = el('p', undefined, 'history-legend mono');
  for (const line of lines) {
    const last = [...line.values].reverse().find((v): v is number => v !== null);
    const item = el('span', undefined, `history-key ${line.className}`);
    item.textContent = `${line.label} ${fixed(last, spec.digits)}${spec.unit}`;
    legend.append(item);
  }
  const range = el(
    'span',
    `${fixed(scale.lo, spec.digits)}–${fixed(scale.hi, spec.digits)}`,
    'muted',
  );
  legend.append(range);
  box.append(legend);
  return box;
}

const roundDate = (r: RoundRecord | undefined): string =>
  r === undefined
    ? ''
    : new Date(r.endedAtMs).toLocaleString(undefined, {
        month: 'short',
        day: 'numeric',
        hour: 'numeric',
        minute: '2-digit',
      });

const lengthLabel = (plannedSec: number): string =>
  plannedSec === 0 ? 'Untimed' : formatClock(plannedSec);

/** The round lengths in the history, shortest first (untimed first). */
export function roundLengths(records: readonly RoundRecord[]): number[] {
  return [...new Set(records.map((r) => r.plannedSec))].sort((a, b) => a - b);
}

/** Fills `root` with the history: the totals and trend, a chart for each metric and the newest rounds. */
export function renderHistory(
  root: HTMLElement,
  records: readonly RoundRecord[],
  past: PastRounds | null = null,
): void {
  renderFiltered(root, records, { lengthSec: null, balls: null }, past);
}

/** Reopening a saved round's dashboard (SPEC 8.3). */
export interface PastRounds {
  /** Whether the round's throws, arcs and still were kept. */
  hasDetail: (record: RoundRecord) => boolean;
  open: (record: RoundRecord) => void;
  /** Deletes the round from the history (the caller asks first). */
  remove: (record: RoundRecord) => void;
}

/** Which rounds the history shows: a round length and a ball count, each null for all. */
export interface HistoryFilter {
  lengthSec: number | null;
  balls: number | null;
}

/** The ball counts in the history, fewest first; rounds saved before the count was kept have none. */
export function ballCounts(records: readonly RoundRecord[]): number[] {
  return [...new Set(records.flatMap((r) => (r.balls === undefined ? [] : [r.balls])))].sort(
    (a, b) => a - b,
  );
}

/** The rounds that pass the filter, in order. */
export function filterRounds(
  records: readonly RoundRecord[],
  filter: HistoryFilter,
): RoundRecord[] {
  return records.filter(
    (r) =>
      (filter.lengthSec === null || r.plannedSec === filter.lengthSec) &&
      (filter.balls === null || r.balls === filter.balls),
  );
}

function renderFiltered(
  root: HTMLElement,
  all: readonly RoundRecord[],
  filter: HistoryFilter,
  past: PastRounds | null,
): void {
  root.replaceChildren();
  if (all.length === 0) {
    root.append(el('p', 'No rounds yet. Finish a round and it is saved here.', 'muted'));
    return;
  }
  const lengths = roundLengths(all);
  const counts = ballCounts(all);
  const filters = el('div', undefined, 'history-filters');
  /** A row of buttons, one pressed: "All" (null) or one of the values. */
  const choices = (
    title: string,
    options: { text: string; value: number; enabled: boolean }[],
    current: number | null,
    apply: (value: number | null) => HistoryFilter,
  ): void => {
    const group = el('div', undefined, 'history-choice');
    group.setAttribute('role', 'group');
    group.setAttribute('aria-label', title);
    group.append(el('span', title, 'history-choice-title'));
    const buttons: [string, number | null, boolean][] = [
      ['All', null, true],
      ...options.map((o): [string, number | null, boolean] => [o.text, o.value, o.enabled]),
    ];
    for (const [text, value, enabled] of buttons) {
      const button = el('button', text);
      button.type = 'button';
      button.disabled = !enabled;
      button.setAttribute('aria-pressed', String(value === current));
      button.addEventListener('click', () => {
        renderFiltered(root, all, apply(value), past);
      });
      group.append(button);
    }
    filters.append(group);
  };
  if (lengths.length > 1) {
    choices(
      'Length',
      lengths.map((l) => ({ text: lengthLabel(l), value: l, enabled: true })),
      filter.lengthSec,
      (lengthSec) => ({ ...filter, lengthSec }),
    );
  }
  if (counts.length > 0) {
    choices(
      'Balls',
      [3, 4, 5].map((n) => ({ text: String(n), value: n, enabled: counts.includes(n) })),
      filter.balls,
      (balls) => ({ ...filter, balls }),
    );
  }
  if (filters.childElementCount > 0) root.append(filters);
  const records = filterRounds(all, filter);
  if (records.length === 0) {
    root.append(el('p', 'No rounds match.', 'muted'));
    return;
  }
  const summary = summarizeHistory(records);
  if (summary === null) return;

  const kpis = el('div', undefined, 'history-kpis');
  const kpi = (label: string, value: string, note?: string): void => {
    const tile = el('div', undefined, 'history-kpi');
    tile.append(
      el('span', value, 'history-kpi-value mono'),
      el('span', label, 'history-kpi-label'),
    );
    if (note !== undefined) tile.append(el('span', note, 'history-kpi-note mono'));
    kpis.append(tile);
  };
  const analyzed = records.flatMap((r) => (r.analysis === undefined ? [] : [r.analysis]));
  const dropRates = analyzed.flatMap((a) => (a.dropsPerMin === null ? [] : [a.dropsPerMin]));
  const lowestDrops = dropRates.length > 0 ? Math.min(...dropRates) : null;
  kpi('rounds', String(summary.rounds));
  kpi('best points', String(summary.bestPoints));
  kpi('average points', String(Math.round(summary.meanPoints)));
  kpi('accuracy', pct(summary.meanAccuracy));
  kpi(
    'last 5 rounds',
    String(Math.round(summary.recentPoints)),
    summary.pointsTrend === null ? 'no trend yet' : `${signed(summary.pointsTrend)} vs before`,
  );
  kpi(
    'longest run',
    analyzed.length > 0 ? String(Math.max(...analyzed.map((a) => a.longestRun))) : '–',
  );
  kpi('lowest drops per min', fixed(lowestDrops, 1));
  root.append(kpis);

  const grid = el('div', undefined, 'history-charts');
  for (const spec of chartSpecs) grid.append(lineChart(spec, records));
  root.append(grid);

  const wrap = el('div', undefined, 'history-table-wrap');
  const table = el('table', undefined, 'history-table mono');
  const head = table.createTHead().insertRow();
  const columns: [string, string][] = [
    ['when', ''],
    ['length', ''],
    ['balls', 'The Balls setting when the round began'],
    ['points', 'Points scored'],
    ['hit', 'Hits of the scored throws'],
    ['throws', 'Scored throws'],
    ['streak', 'Longest streak of hits'],
    ['run', 'Most throws in a row without a drop'],
    ['drops/min', 'Drops per minute (2 s without a throw)'],
    ['BPM', 'Throws per minute, not counting gaps'],
    ['spread', 'Typical distance of a peak from its target, in target radii'],
    ['own', 'How tightly the peaks cluster, in target radii, wherever the targets are'],
    ['on tempo', 'Throws on the metronome’s tempo'],
    ['', ''],
  ];
  for (const [h, hint] of columns) {
    const th = el('th', h);
    if (hint !== '') th.title = hint;
    head.append(th);
  }
  const body = table.createTBody();
  const firstShown = Math.max(0, records.length - shownRounds);
  for (let index = records.length - 1; index >= firstShown; index--) {
    const r = records[index];
    if (r === undefined) continue;
    const row = body.insertRow();
    row.dataset.round = String(index);
    const acc = accuracyOf(r);
    const a = r.analysis;
    const cells = [
      new Date(r.endedAtMs).toLocaleString(undefined, {
        month: 'short',
        day: 'numeric',
        hour: 'numeric',
        minute: '2-digit',
      }),
      r.plannedSec === 0
        ? `${formatClock(Math.round(r.durationSec))} (open)`
        : formatClock(r.plannedSec),
      r.balls === undefined ? '–' : String(r.balls),
      String(r.points),
      `${String(r.hits)}/${String(r.throws)} ${pct(acc)}`,
      String(r.throws),
      String(r.bestStreak),
      a === undefined ? '–' : String(a.longestRun),
      fixed(a?.dropsPerMin, 1),
      fixed(a?.bpm, 0),
      fixed(a?.spreadTargetRadii, 2),
      fixed(a?.spreadOwnRadii, 2),
      // Only a round played with the metronome has it (SPEC 5.10).
      r.metronome === undefined
        ? '–'
        : `${String(r.metronome.onTempo)}/${String(r.throws)} at ${String(r.metronome.bpm)}`,
    ];
    for (const c of cells) row.insertCell().textContent = c;
    const openCell = row.insertCell();
    if (past?.hasDetail(r) === true) {
      const open = el('button', 'Open');
      open.type = 'button';
      open.title = 'Show this round’s dashboard again';
      open.addEventListener('click', () => {
        past.open(r);
      });
      openCell.append(open);
    }
    if (past !== null) {
      const empty = r.throws === 0;
      const del = el('button', 'Delete', empty ? 'danger' : undefined);
      del.type = 'button';
      del.title = empty
        ? 'No throws in this round (probably started by mistake): delete it'
        : 'Delete this round';
      del.addEventListener('click', () => {
        past.remove(r);
      });
      openCell.append(del);
    }
  }
  wrap.append(table);
  root.append(wrap);
  // Rolling over a point or a row marks that round in every chart and in the table.
  const mark = (round: string | null): void => {
    for (const node of root.querySelectorAll('.hl')) node.classList.remove('hl');
    if (round === null) return;
    for (const node of root.querySelectorAll(`[data-round="${round}"]`)) node.classList.add('hl');
  };
  root.onmouseover = (e) => {
    mark((e.target as Element).closest<HTMLElement>('[data-round]')?.dataset.round ?? null);
  };
  root.onmouseleave = () => {
    mark(null);
  };
  if (records.some((r) => r.analysis === undefined)) {
    root.append(
      el(
        'p',
        'Rounds saved before this version have no spread, drop or tempo numbers (–).',
        'muted',
      ),
    );
  }
}
