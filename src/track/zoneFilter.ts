/**
 * Keeps what the tracker is fed to a zone: whether a point, or a box's center, is inside it. The
 * zone itself is made in `game/trackingZone.ts` (SPEC 5.2b). Pure; unmirrored video pixels.
 */
import type { Box } from '../detect/types';

export function inZone(zone: Box, xPx: number, yPx: number): boolean {
  return xPx >= zone.x1 && xPx <= zone.x2 && yPx >= zone.y1 && yPx <= zone.y2;
}

/** The items whose box center is in the zone; all of them when there is no zone. */
export function detectionsInZone<T extends { box: Box }>(
  zone: Box | null,
  detections: readonly T[],
): readonly T[] {
  if (zone === null) return detections;
  return detections.filter((d) =>
    inZone(zone, (d.box.x1 + d.box.x2) / 2, (d.box.y1 + d.box.y2) / 2),
  );
}
