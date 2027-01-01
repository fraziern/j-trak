/**
 * The time series across the bottom of the dashboard (SPEC 5.8): each circle's offsets from its
 * target center, and the tempo, on one time axis. Drawn at the element's pixel size, so text and
 * lines are never stretched; `dashboardView` redraws on a size change.
 */
import { formatClock } from '../../game/drill';
import { dropPeriods, dropSec, type Period } from '../../game/drop';
import type { Side } from '../../game/hits';
import type { RoundThrow } from '../../game/roundLog';
import { onTempoTolerance } from '../../game/metronome';
import type { Tempo } from '../../game/roundMetrics';
import { offsetExtent, timeTicks } from './chartMath';
import { el, svgEl } from '../dom';
import { offsetText, rightRadii } from './scatterView';

/** A circle's line also breaks after this long without a throw to it. */
const lineBreakSec = 4;
const pad = { left: 44, right: 12, top: 6, bottom: 6, axis: 16 } as const;

interface Point {
  tSec: number;
  value: number;
  /** A new number starts a new line. */
  run: number;
  title: string;
}

export interface Chart {
  label: string;
  series: { className: string; points: Point[] }[];
  yMin: number;
  yMax: number;
  /** Horizontal lines: their value, label ('' for none) and class. */
  rules: { at: number; label: string; className: string }[];
  empty: string;
}

export function offsetPoints(
  throws: readonly RoundThrow[],
  value: (t: RoundThrow) => number,
  leftSide: Side,
  drops: readonly Period[] = [],
): Point[] {
  let run = 0;
  let last: RoundThrow | null = null;
  return [...throws]
    .sort((a, b) => a.tSec - b.tSec)
    .map((t) => {
      if (last !== null) {
        const from = last.tSec;
        const dropped = drops.some((d) => d.fromSec >= from && d.fromSec < t.tSec);
        if (dropped || t.segment !== last.segment || t.tSec - from > lineBreakSec) run++;
      }
      last = t;
      return {
        tSec: t.tSec,
        value: value(t),
        run,
        title: `${formatClock(Math.floor(t.tSec))} · ${t.hit ? 'hit' : 'miss'} · ${offsetText(t, leftSide)}`,
      };
    });
}

export interface SeriesData {
  throws: readonly RoundThrow[];
  endSec: number;
  tempo: Tempo;
  /** The metronome's BPM when the round had it (SPEC 5.10): drawn as a line with its on-tempo band. */
  metronomeBpm?: number;
  /** The video-space side of the circle drawn on the left, and of the one on the right. */
  sides: readonly [Side, Side];
}

/** How the offset charts are split: a chart per direction (a line per side) or a chart per side. */
export type SeriesSplit = 'direction' | 'side';

const offsetRules: Chart['rules'] = [
  { at: 0, label: '0', className: 'dash-center' },
  { at: 1, label: '+1', className: 'dash-edge' },
  { at: -1, label: '−1', className: 'dash-edge' },
];

export function offsetCharts(
  data: SeriesData,
  drops: readonly Period[],
  split: SeriesSplit,
): Chart[] {
  const extent = offsetExtent(data.throws.flatMap((t) => [t.upRadii, t.outRadii]));
  const base = { yMin: -extent, yMax: extent, rules: offsetRules, empty: 'no throws' };
  const own = data.sides.map((side) => data.throws.filter((t) => t.side === side));
  const sideClass = ['dash-left', 'dash-right'] as const;
  const leftSide = data.sides[0];
  const right = (t: RoundThrow): number => rightRadii(t, leftSide);
  if (split === 'direction') {
    return [
      ['Height (+ above target)', (t: RoundThrow) => t.upRadii],
      ['Sideways (+ right, − left)', right],
    ].map(([label, value]): Chart => ({
      ...base,
      label: label as string,
      series: own.map((throws, i) => ({
        className: sideClass[i] ?? 'dash-left',
        points: offsetPoints(throws, value as (t: RoundThrow) => number, leftSide, drops),
      })),
    }));
  }
  return own.map((throws, i): Chart => ({
    ...base,
    label: i === 0 ? 'Left circle' : 'Right circle',
    series: [
      { className: 'dash-up', points: offsetPoints(throws, (t) => t.upRadii, leftSide, drops) },
      { className: 'dash-out', points: offsetPoints(throws, right, leftSide, drops) },
    ],
  }));
}

export function tempoChart(data: SeriesData): Chart {
  const { series, averageBpm, minBpm, maxBpm } = data.tempo;
  const target = data.metronomeBpm;
  const lowBpm = Math.min(minBpm ?? Infinity, target === undefined ? Infinity : target);
  const highBpm = Math.max(maxBpm ?? 0, target ?? 0);
  const yMin = Math.floor(((Number.isFinite(lowBpm) ? lowBpm : 0) * 0.9) / 10) * 10;
  const yMax = Math.max(yMin + 20, Math.ceil((highBpm * 1.1) / 10) * 10);
  const rules: Chart['rules'] =
    series.length === 0
      ? []
      : [
          { at: yMin, label: String(yMin), className: 'dash-edge' },
          { at: yMax, label: String(yMax), className: 'dash-edge' },
        ];
  if (target !== undefined) {
    // The metronome's tempo, and the band around it that counts as on tempo.
    rules.push(
      { at: target * (1 - onTempoTolerance), label: '', className: 'dash-edge' },
      { at: target * (1 + onTempoTolerance), label: '', className: 'dash-edge' },
      { at: target, label: `${String(target)} metronome`, className: 'dash-center' },
    );
  }
  if (series.length > 0 && averageBpm !== null) {
    rules.push({ at: averageBpm, label: String(Math.round(averageBpm)), className: 'dash-center' });
  }
  return {
    label: 'Tempo (BPM)',
    series: [
      {
        className: 'dash-bpm',
        points: series.map((p) => ({
          tSec: p.tSec,
          value: p.bpm,
          run: p.run,
          title: `${formatClock(Math.floor(p.tSec))} · ${p.bpm.toFixed(0)} BPM`,
        })),
      },
    ],
    yMin,
    yMax,
    rules,
    empty: 'not enough throws in a row for a tempo line',
  };
}

function drawChart(
  chart: Chart,
  endSec: number,
  peakTimesSec: readonly number[],
  drops: readonly Period[],
  widthPx: number,
  heightPx: number,
  withAxis: boolean,
): SVGSVGElement {
  const svg = svgEl('svg', {
    width: widthPx,
    height: heightPx,
    role: 'img',
    'aria-label': `${chart.label} over the round`,
  });
  const bottom = heightPx - pad.bottom - (withAxis ? pad.axis : 0);
  const x = (tSec: number): number => pad.left + (tSec / endSec) * (widthPx - pad.left - pad.right);
  const y = (v: number): number => {
    const clamped = Math.min(chart.yMax, Math.max(chart.yMin, v));
    return bottom - ((clamped - chart.yMin) / (chart.yMax - chart.yMin)) * (bottom - pad.top);
  };
  // Drops are shaded, behind everything else.
  for (const { fromSec, toSec } of drops) {
    svg.append(
      svgEl('rect', {
        x: x(fromSec),
        y: pad.top,
        width: Math.max(0, x(toSec) - x(fromSec)),
        height: Math.max(0, bottom - pad.top),
        class: 'dash-drop',
      }),
    );
  }
  // Every peak of both circles, on every chart: their spacing shows the tempo.
  for (const t of peakTimesSec) {
    svg.append(svgEl('line', { x1: x(t), x2: x(t), y1: pad.top, y2: bottom, class: 'dash-beat' }));
  }
  for (const t of withAxis ? timeTicks(endSec) : []) {
    const anchor = x(t) > widthPx - 30 ? 'end' : 'middle';
    svg.append(
      svgEl('line', { x1: x(t), x2: x(t), y1: bottom, y2: bottom + 4, class: 'dash-axis' }),
      svgEl(
        'text',
        { x: x(t), y: heightPx - 5, 'text-anchor': anchor, class: 'dash-tick' },
        formatClock(t),
      ),
    );
  }
  for (const rule of chart.rules) {
    const at = y(rule.at);
    svg.append(
      svgEl('line', {
        x1: pad.left,
        x2: widthPx - pad.right,
        y1: at,
        y2: at,
        class: rule.className,
      }),
      svgEl(
        'text',
        { x: pad.left - 6, y: at + 4, 'text-anchor': 'end', class: 'dash-tick' },
        rule.label,
      ),
    );
  }
  for (const { className, points } of chart.series) {
    const group = svgEl('g', { class: className });
    const runs = new Map<number, Point[]>();
    for (const p of points) runs.set(p.run, [...(runs.get(p.run) ?? []), p]);
    for (const run of runs.values()) {
      const path = run.map((p) => `${x(p.tSec).toFixed(1)},${y(p.value).toFixed(1)}`).join(' ');
      group.append(svgEl('polyline', { points: path }));
    }
    for (const p of points) {
      const mark = svgEl('g');
      const at = { cx: x(p.tSec), cy: y(p.value) };
      // A hollow mark is a value beyond the axis, drawn at its edge.
      const beyond = p.value > chart.yMax || p.value < chart.yMin;
      mark.append(
        svgEl('title', {}, p.title),
        svgEl('circle', { ...at, r: 8, class: 'dash-hit-area' }),
        svgEl('circle', { ...at, r: 2.5, class: beyond ? 'dash-mark beyond' : 'dash-mark' }),
      );
      group.append(mark);
    }
    svg.append(group);
  }
  if (chart.series.every((s) => s.points.length === 0)) {
    svg.append(
      svgEl(
        'text',
        { x: widthPx / 2, y: (pad.top + bottom) / 2, 'text-anchor': 'middle', class: 'dash-tick' },
        chart.empty,
      ),
    );
  }
  return svg;
}

/**
 * Builds the section and returns the function that draws the charts into it; call it once the
 * section is on screen and again when its size changes.
 */
export function renderSeries(root: HTMLElement, data: SeriesData): () => void {
  const peakTimesSec = data.throws.map((t) => t.tSec);
  const drops = dropPeriods(peakTimesSec, data.endSec);
  let split: SeriesSplit = 'direction';
  let rows: { chart: Chart; row: HTMLElement; holder: HTMLElement }[] = [];

  const head = el('div', undefined, 'dash-series-head');
  const title = el('h3', undefined, 'dash-split');
  const tabs = (['direction', 'side'] as const).map((value) => {
    const tab = el('button', value === 'direction' ? 'Direction' : 'Side', 'dash-split-tab');
    tab.setAttribute('type', 'button');
    tab.addEventListener('click', () => {
      if (split === value) return;
      split = value;
      build();
      draw();
    });
    return { value, tab };
  });
  title.append(...tabs.map((t) => t.tab));
  const legend = el('div', undefined, 'dash-legend');
  head.append(title, legend);

  function legendItems(): void {
    legend.replaceChildren();
    const items =
      split === 'direction'
        ? ([
            ['dash-left', 'left circle'],
            ['dash-right', 'right circle'],
          ] as const)
        : ([
            ['dash-up', 'height (+ above target)'],
            ['dash-out', 'sideways (+ right, − left)'],
          ] as const);
    for (const [className, text] of items) {
      const item = el('span');
      item.append(el('i', undefined, className), document.createTextNode(text));
      legend.append(item);
    }
    legend.append(
      el(
        'span',
        `units: target radii; dashed lines are ±1; upright lines are peaks; shaded: drops (${String(dropSec)} s+ without a throw)`,
        'muted',
      ),
    );
  }

  function build(): void {
    for (const { value, tab } of tabs) {
      tab.setAttribute('aria-pressed', String(value === split));
      tab.classList.toggle('active', value === split);
    }
    legendItems();
    rows = [...offsetCharts(data, drops, split), tempoChart(data)].map((chart) => {
      const row = el('div', undefined, 'dash-chart');
      const holder = el('div', undefined, 'dash-chart-plot');
      row.append(el('h4', chart.label), holder);
      return { chart, row, holder };
    });
    root.replaceChildren(head, ...rows.map((r) => r.row));
  }
  build();

  function draw(): void {
    rows.forEach(({ chart, holder }, i) => {
      const { clientWidth, clientHeight } = holder;
      if (clientWidth <= 0 || clientHeight <= 0) return;
      holder.replaceChildren(
        drawChart(
          chart,
          data.endSec,
          peakTimesSec,
          drops,
          clientWidth,
          clientHeight,
          i === rows.length - 1,
        ),
      );
    });
  }
  return draw;
}
