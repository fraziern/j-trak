/**
 * Every peak of the round on a dimmed still, colored by when it happened (SPEC 5.8), or, with the
 * switch on Trails, every counted throw's arc in the color of its direction (SPEC 8.1). The data stays in
 * unmirrored video pixels; mirroring is one transform on the drawn group.
 */
import { formatClock } from '../../game/drill';
import type { Side } from '../../game/hits';
import type { RoundThrow } from '../../game/roundLog';
import type { TargetPair } from '../../game/targets';
import { screenDirection, type Arc, type ArcDirection } from '../../game/throwArcs';
import { screenSide } from '../statsPanel';
import { directionColors } from '../throwArcs';
import {
  arcPathD,
  arcPointsInFrame,
  cropRect,
  timeColor,
  timeGradient,
  viewBoxOf,
} from './chartMath';
import { el, svgEl } from '../dom';

/** The peaks are added to the picture one by one, oldest first, one every this many ms (50 a second). */
export const DOT_ADD_INTERVAL_MS = 20;

/** What the picture shows: a dot for each peak, or the arc of each throw. */
export type ScatterView = 'peaks' | 'trails';

export interface ScatterData {
  throws: readonly RoundThrow[];
  endSec: number;
  targets: TargetPair | null;
  frame: { widthPx: number; heightPx: number };
  /** A data URL of the frame at the start of the round, or null for a plain background. */
  stillUrl: string | null;
  mirrored: boolean;
  /** The arcs of the round's counted throws, for the Trails view (none: the switch is off). */
  arcs: readonly Arc[];
}

/**
 * The sideways offset from the target as seen on screen, in target radii: right of it is positive.
 * `leftSide` is the video-space side of the circle drawn on the left.
 */
export const rightRadii = (t: RoundThrow, leftSide: Side): number =>
  t.side === leftSide ? -t.outRadii : t.outRadii;

export const offsetText = (t: RoundThrow, leftSide: Side): string => {
  const right = rightRadii(t, leftSide);
  return (
    `${Math.abs(t.upRadii).toFixed(1)} ${t.upRadii >= 0 ? 'high' : 'low'}, ` +
    `${Math.abs(right).toFixed(1)} ${right >= 0 ? 'right' : 'left'} (radii)`
  );
};

const directionLabels: Record<ArcDirection, string> = {
  ltr: 'left to right',
  rtl: 'right to left',
};

function plot(data: ScatterData, view: ScatterView): SVGSVGElement {
  const { frame, targets, mirrored } = data;
  const trails = view === 'trails';
  // The trails reach from the hands up to the peaks and down again: crop to all of them.
  const arcPoints = trails ? arcPointsInFrame(data.arcs, frame.widthPx, frame.heightPx) : [];
  const crop = cropRect(
    arcPoints.length > 0 ? arcPoints : data.throws,
    targets,
    frame.widthPx,
    frame.heightPx,
  );
  const svg = svgEl('svg', {
    viewBox: viewBoxOf(crop, frame.widthPx, mirrored),
    class: 'dash-scatter',
    role: 'img',
    'aria-label': trails
      ? 'The path of every counted throw on the picture, one color for each direction it travels'
      : 'Throw peaks on the picture, lighter early in the round and darker later',
  });
  const group = svgEl(
    'g',
    mirrored ? { transform: `translate(${String(frame.widthPx)} 0) scale(-1 1)` } : {},
  );
  const size = { width: frame.widthPx, height: frame.heightPx };
  group.append(svgEl('rect', { ...size, class: 'dash-backdrop' }));
  if (data.stillUrl !== null) {
    group.append(svgEl('image', { ...size, href: data.stillUrl, class: 'dash-still' }));
  }
  if (targets !== null) {
    const centerPx = (targets.left.xPx + targets.right.xPx) / 2;
    group.append(
      svgEl('line', { x1: centerPx, x2: centerPx, y1: 0, y2: frame.heightPx, class: 'dash-guide' }),
    );
  }
  if (trails) {
    for (const arc of data.arcs) {
      const path = svgEl('path', {
        d: arcPathD(arc.points),
        stroke: directionColors[screenDirection(arc.direction, mirrored)],
        class: 'dash-arc',
      });
      path.append(
        svgEl(
          'title',
          {},
          `${formatClock(Math.floor(arc.peak.tSec))} · ${directionLabels[screenDirection(arc.direction, mirrored)]}`,
        ),
      );
      group.append(path);
    }
  }
  // Oldest first, so later throws lie on top; they pop in in that order (`.dash-dot` in style.css).
  const dots = trails ? [] : [...data.throws].sort((a, b) => a.tSec - b.tSec);
  for (const [i, t] of dots.entries()) {
    const dot = svgEl('circle', {
      cx: t.xPx,
      cy: t.yPx,
      r: crop.widthPx * 0.007,
      fill: timeColor(t.tSec / data.endSec),
      class: 'dash-dot',
    });
    dot.style.animationDelay = `${String(i * DOT_ADD_INTERVAL_MS)}ms`;
    dot.append(
      svgEl(
        'title',
        {},
        `${formatClock(Math.floor(t.tSec))} · ${screenSide(t.side, mirrored)} · ` +
          `${t.hit ? `hit ${String(t.score)}` : 'miss'} · ${offsetText(t, screenSide('left', mirrored))}`,
      ),
    );
    group.append(dot);
  }
  // Over the dots, so a thick cluster cannot hide the circle it was aimed at.
  for (const c of targets === null ? [] : [targets.left, targets.right]) {
    group.append(svgEl('circle', { cx: c.xPx, cy: c.yPx, r: c.radiusPx, class: 'dash-target' }));
    group.append(
      svgEl('circle', { cx: c.xPx, cy: c.yPx, r: crop.widthPx * 0.0025, class: 'dash-pin' }),
    );
  }
  svg.append(group);
  return svg;
}

/** The legend under the title: the time ramp for the peaks, the two direction colors for the trails. */
function legendFor(data: ScatterData, view: ScatterView): HTMLElement {
  const legend = el('div', undefined, 'dash-time-legend mono');
  if (view === 'trails') {
    for (const direction of ['ltr', 'rtl'] as const) {
      const swatch = el('i', undefined, 'dash-direction-swatch');
      swatch.style.background = directionColors[direction];
      legend.append(swatch, el('span', directionLabels[direction]));
    }
    return legend;
  }
  const bar = el('span', undefined, 'dash-ramp');
  bar.style.background = timeGradient();
  legend.append(
    el('span', 'start 0:00'),
    bar,
    el('span', `${formatClock(Math.round(data.endSec))} end`),
  );
  return legend;
}

export function renderScatter(root: HTMLElement, data: ScatterData): void {
  const title = el('h3', 'Peaks');
  const holder = el('div', undefined, 'dash-plot');
  const legendSlot = el('div', undefined, 'dash-legend-slot');
  const buttons = new Map<ScatterView, HTMLButtonElement>();
  const show = (view: ScatterView): void => {
    title.textContent = view === 'peaks' ? 'Peaks' : 'Trails';
    legendSlot.replaceChildren(legendFor(data, view));
    holder.replaceChildren(plot(data, view));
    const empty = view === 'peaks' ? data.throws.length === 0 : data.arcs.length === 0;
    if (empty) {
      holder.append(
        el(
          'p',
          view === 'peaks' ? 'No scored throws this round.' : 'No trails this round.',
          'dash-empty',
        ),
      );
    }
    for (const [v, button] of buttons) button.setAttribute('aria-pressed', String(v === view));
  };
  const switcher = el('div', undefined, 'dash-switch');
  switcher.setAttribute('role', 'group');
  switcher.setAttribute('aria-label', 'What the picture shows');
  for (const [view, label] of [
    ['peaks', 'Peaks'],
    ['trails', 'Trails'],
  ] as const) {
    const button = el('button', label);
    button.type = 'button';
    if (view === 'trails' && data.arcs.length === 0) {
      button.disabled = true;
      button.title = 'No trails were recorded for this round';
    }
    button.addEventListener('click', () => {
      show(view);
    });
    buttons.set(view, button);
    switcher.append(button);
  }
  const head = el('div', undefined, 'dash-peaks-head');
  head.append(title, switcher);
  root.replaceChildren(head, legendSlot, holder);
  show('peaks');
}
