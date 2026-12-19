/**
 * The tracking zone (SPEC 5.2b): the pattern box grown by margins. Detections and color-search
 * blobs outside it are kept from the tracker, so lamps and other lit things far from the pattern
 * cannot start or pull a track. Pure; unmirrored video pixels.
 */
import type { PatternBox } from './patternBox';
import type { TargetPair } from './targets';

export interface ZoneMargins {
  /** Added left and right, in box widths. */
  side: number;
  /** Added above, in box heights. */
  top: number;
  /** Added below, in box heights: hands and catches are often under the box. */
  bottom: number;
}

/**
 * On the clips with dumped detections (boxes sized from their throws, `autoBox`), labeled balls got
 * at most 0.40 widths beyond the sides, 0.39 heights above and 1.18 heights below. Live, a ball got
 * to 7 px inside a side margin of 0.5, so the sides have 0.6.
 */
export const defaultZoneMargins: ZoneMargins = { side: 0.6, top: 0.75, bottom: 1.5 };

/** The zone around `box`. It may reach past the frame, which does no harm. */
export function trackingZone(
  box: PatternBox,
  margins: ZoneMargins = defaultZoneMargins,
): PatternBox {
  const widthPx = box.x2 - box.x1;
  const heightPx = box.y2 - box.y1;
  return {
    x1: box.x1 - margins.side * widthPx,
    x2: box.x2 + margins.side * widthPx,
    y1: box.y1 - margins.top * heightPx,
    y2: box.y2 + margins.bottom * heightPx,
  };
}

/** Room kept around a target circle's center, in radii: throws at it land around it, not only in it. */
const targetReachRadii = 3;

/**
 * The zone the tracker listens in now, or null for everywhere: with the zone switched off
 * (`margins` null), without a box, and between rounds, where the juggler may be somewhere new and the
 * throws define the next box. It stretches to take in the targets, which can be dragged away from
 * the box: a throw at a target must not be ignored.
 */
export function activeZone(state: {
  margins: ZoneMargins | null;
  box: PatternBox | null;
  /** A round is on, or its Start countdown. */
  inRound: boolean;
  targets: TargetPair | null;
}): PatternBox | null {
  const { margins, box, inRound, targets } = state;
  if (margins === null || box === null || !inRound) return null;
  const zone = trackingZone(box, margins);
  for (const c of targets === null ? [] : [targets.left, targets.right]) {
    const reachPx = targetReachRadii * c.radiusPx;
    zone.x1 = Math.min(zone.x1, c.xPx - reachPx);
    zone.x2 = Math.max(zone.x2, c.xPx + reachPx);
    zone.y1 = Math.min(zone.y1, c.yPx - reachPx);
    zone.y2 = Math.max(zone.y2, c.yPx + reachPx);
  }
  return zone;
}

/**
 * Reads the dev parameter `?zone=`: "off" (null), or JSON overriding some margins. Anything
 * missing or not a number of 0 or more keeps its default.
 */
export function parseZoneParam(value: string | null): ZoneMargins | null {
  if (value === 'off') return null;
  const margins = { ...defaultZoneMargins };
  if (value === null || value === '') return margins;
  let given: unknown;
  try {
    given = JSON.parse(value);
  } catch {
    return margins;
  }
  if (typeof given !== 'object' || given === null) return margins;
  for (const key of ['side', 'top', 'bottom'] as const) {
    const v = (given as Partial<Record<string, unknown>>)[key];
    if (typeof v === 'number' && v >= 0) margins[key] = v;
  }
  return margins;
}
