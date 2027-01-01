import { ballColorOf, isBallClass, type DetectorModel } from '../detect/models';
import type { Detection } from '../detect/types';
import type { PatternBox } from '../game/patternBox';
import { inZone } from '../track/zoneFilter';
import type { OverlayView } from './videoCanvas';

/** Box colors for the ball colors a fine-tuned model names (as in the labeler). */
const ballColorCss: Readonly<Record<string, string>> = {
  red: '#ff4d4d',
  green: '#4dff6a',
  blue: '#4da3ff',
  unknown: '#ffffff',
  purple: '#c07dff',
  white: '#f2f2f2',
  lightblue: '#5ef2ff',
};
const genericBallCss = '#39ff14';
const otherClassCss = '#ffb020';
/** Opacity of a box the tracker ignores for being outside the tracking zone. */
const ignoredAlpha = 0.25;

/** Stroke color: the named ball color, green for a COCO ball, amber for any other class. */
export function detectionColor(model: DetectorModel | null, classId: number): string {
  if (model === null) return otherClassCss;
  const color = ballColorOf(model, classId);
  if (color !== null) return ballColorCss[color] ?? genericBallCss;
  return isBallClass(model, classId) ? genericBallCss : otherClassCss;
}

/**
 * Draws detection boxes. Called as a VideoCanvas overlay, so boxes are given in unmirrored
 * video pixels and the context's transform does any mirroring. A box whose center is outside
 * `zone` is drawn faintly: the tracker does not get it (SPEC 5.2b).
 */
export function drawDetections(
  ctx: CanvasRenderingContext2D,
  view: OverlayView,
  detections: readonly Detection[],
  model: DetectorModel | null,
  zone: PatternBox | null = null,
): void {
  ctx.lineWidth = Math.max(2, view.heightPx / 360);
  for (const { box, classId } of detections) {
    const used = zone === null || inZone(zone, (box.x1 + box.x2) / 2, (box.y1 + box.y2) / 2);
    ctx.globalAlpha = used ? 1 : ignoredAlpha;
    ctx.strokeStyle = detectionColor(model, classId);
    ctx.strokeRect(box.x1, box.y1, box.x2 - box.x1, box.y2 - box.y1);
  }
  ctx.globalAlpha = 1;
}
