/**
 * Visible arcs (SPEC 8.1). Pure: no DOM, no clock. When a throw's peak is scored, its whole arc,
 * launch to catch, is rebuilt from the peak's parabola and kept so the player can see where the
 * round's throws went. Everything is in unmirrored video pixels, as the tracker's positions are.
 *
 * The arc is the fit the peak detector made, not the measured path: apex and gravity give the
 * height, a straight line gives x. The launch is the oldest tracked point that still lies on that
 * parabola (the ball held in the hand does not), and the catch is the launch mirrored about the
 * apex, so the arc is smooth, ignores detector jitter, and carries on through the part of a high
 * throw that leaves the top of the frame.
 */
import type { Peak } from '../track/peakDetector';
import type { TrailPoint } from '../track/trackManager';
import type { Pt } from './trailShape';

/** Points along an arc: enough for a smooth curve. */
const arcPointCount = 24;

/** Which way an arc travels from the throw to the catch: left to right or right to left. */
export type ArcDirection = 'ltr' | 'rtl';

/**
 * The direction as the player sees it. The arcs are in unmirrored video pixels; a mirrored display
 * flips them, so an arc that goes left to right in the video goes right to left on the screen.
 */
export function screenDirection(direction: ArcDirection, mirrored: boolean): ArcDirection {
  if (!mirrored) return direction;
  return direction === 'ltr' ? 'rtl' : 'ltr';
}

export interface Arc {
  /** The peak the arc belongs to, to score it again (auto-correct). */
  peak: Peak;
  /** Which way it travels, launch to catch, in video space (`screenDirection` for the display). */
  direction: ArcDirection;
  /** Launch to catch, oldest first. */
  points: Pt[];
  startSec: number;
  endSec: number;
}

export interface ArcOptions {
  /** The ball's size, which scales how far from the parabola a point may be. */
  ballSizePx: number;
  /** Fewest tracked points on the parabola for an arc. Default 4, like the peak fit. */
  minSamples?: number;
  /** A point is on the parabola when it is within this many ball sizes of it. Default 0.2. */
  toleranceFrac?: number;
}

/**
 * The arc of the throw behind `peak`, from the track's trail and the gravity in px/s². Null when too
 * few tracked points lie on the parabola, or none was seen before the apex (no launch to start
 * from).
 */
export function buildArc(
  peak: Peak,
  trail: readonly TrailPoint[],
  gPxPerS2: number,
  options: ArcOptions,
): Arc | null {
  if (!(gPxPerS2 > 0) || !Number.isFinite(gPxPerS2)) return null;
  const minSamples = options.minSamples ?? 4;
  const tolPx = Math.max(4, (options.toleranceFrac ?? 0.2) * options.ballSizePx);
  const onParabola = (p: TrailPoint): boolean => {
    const dt = p.tSec - peak.tSec;
    return Math.abs(p.yPx - (peak.yPx + 0.5 * gPxPerS2 * dt * dt)) <= tolPx;
  };
  // Walk back from the newest point near the apex over the points on the parabola; two misses in
  // a row end it (one outlier does not).
  let firstIndex = -1;
  let misses = 0;
  let lastIndex = -1;
  for (let i = trail.length - 1; i >= 0; i--) {
    const p = trail[i];
    if (p === undefined) continue;
    if (p.tSec > peak.tSec + 0.5) continue; // well after the apex: not part of the flight shown
    if (lastIndex < 0) lastIndex = i;
    if (onParabola(p)) {
      firstIndex = i;
      misses = 0;
    } else if (++misses >= 2) {
      break;
    }
  }
  if (firstIndex < 0) return null;
  const used = trail.slice(firstIndex, lastIndex + 1).filter(onParabola);
  if (used.length < minSamples) return null;
  const startSec = used[0]?.tSec ?? peak.tSec;
  if (!(startSec < peak.tSec)) return null; // nothing seen rising: no launch to start from
  const endSec = 2 * peak.tSec - startSec;
  // x is a straight line through the apex: its slope is the least-squares slope of the points.
  const meanT = used.reduce((sum, p) => sum + p.tSec, 0) / used.length;
  const meanX = used.reduce((sum, p) => sum + p.xPx, 0) / used.length;
  let sxt = 0;
  let stt = 0;
  for (const p of used) {
    sxt += (p.tSec - meanT) * (p.xPx - meanX);
    stt += (p.tSec - meanT) ** 2;
  }
  const vxPxPerS = stt > 0 ? sxt / stt : 0;
  const at = (tSec: number): Pt => {
    const dt = tSec - peak.tSec;
    return { xPx: peak.xPx + vxPxPerS * dt, yPx: peak.yPx + 0.5 * gPxPerS2 * dt * dt };
  };
  const points: Pt[] = [];
  for (let k = 0; k < arcPointCount; k++) {
    points.push(at(startSec + ((endSec - startSec) * k) / (arcPointCount - 1)));
  }
  // Straight up and down is a tie: it counts as left to right.
  const direction: ArcDirection = vxPxPerS >= 0 ? 'ltr' : 'rtl';
  return { peak, direction, points, startSec, endSec };
}

/** How long an arc stays on screen after the ball is caught, fading, seconds. */
export const defaultArcFadeSec = 4;
/** Arcs kept per round for the dashboard (a 5-minute round throws a few hundred). */
export const defaultMaxArcs = 1000;

export interface FadingArc {
  arc: Arc;
  /** 1 while the ball is in the air, then falling to 0 over the fade time. */
  alpha: number;
}

/**
 * The arcs of a round. Every scored throw's arc is kept with whether it counts (a peak scored low,
 * or not at all, leaves nothing on screen), because auto-correcting the targets scores throws
 * again and a low pass can become a counted throw. The screen shows the counted arcs of the last few
 * seconds, fading; the dashboard shows all the counted ones.
 */
export class ArcStore {
  private entries: { arc: Arc; counted: boolean }[] = [];

  constructor(private readonly maxArcs = defaultMaxArcs) {
    if (!(maxArcs >= 1) || !Number.isInteger(maxArcs)) {
      throw new RangeError('maxArcs must be a positive integer');
    }
  }

  add(arc: Arc, counted: boolean): void {
    this.entries.push({ arc, counted });
    if (this.entries.length > this.maxArcs) {
      this.entries = this.entries.slice(this.entries.length - this.maxArcs);
    }
  }

  /** Scored again: the arc of `peak` counts or does not. */
  setCounted(peak: Peak, counted: boolean): void {
    const entry = this.entries.find((e) => e.arc.peak === peak);
    if (entry !== undefined) entry.counted = counted;
  }

  /**
   * The counted arcs to draw at media time `nowSec`, oldest first, each with its opacity: full until
   * the catch, then fading out over `fadeSec`. An arc from a later time (the clip looped or was
   * rewound) is not shown.
   */
  visible(nowSec: number, fadeSec = defaultArcFadeSec): FadingArc[] {
    const shown: FadingArc[] = [];
    for (const { arc, counted } of this.entries) {
      if (!counted || nowSec < arc.peak.tSec) continue;
      const alpha = nowSec <= arc.endSec ? 1 : 1 - (nowSec - arc.endSec) / fadeSec;
      if (alpha > 0) shown.push({ arc, alpha });
    }
    return shown;
  }

  /** All the counted arcs, oldest first: the round's trails on the dashboard. */
  counted(): Arc[] {
    return this.entries.filter((e) => e.counted).map((e) => e.arc);
  }

  get size(): number {
    return this.entries.length;
  }

  clear(): void {
    this.entries = [];
  }
}
