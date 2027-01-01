import type { PatternBox } from '../game/patternBox';
import { centerXPx } from '../game/patternBox';
import type { OverlayView } from './videoCanvas';

/** The tracking zone around the box (SPEC 5.2b), drawn with the tracker aids; faded between rounds. */
export function drawTrackingZone(
  ctx: CanvasRenderingContext2D,
  view: OverlayView,
  zone: PatternBox,
  idle: boolean,
): void {
  const lineWidth = Math.max(2, view.heightPx / 360);
  ctx.lineWidth = lineWidth;
  ctx.strokeStyle = '#fb4';
  ctx.globalAlpha = idle ? 0.5 : 1;
  ctx.setLineDash([lineWidth * 6, lineWidth * 4]);
  ctx.strokeRect(zone.x1, zone.y1, zone.x2 - zone.x1, zone.y2 - zone.y1);
  ctx.setLineDash([]);
  ctx.globalAlpha = 1;
}

/**
 * Draws the pattern box: an outline, eight grab handles and the dashed center line the targets
 * will be mirrored about (SPEC 3.3). A VideoCanvas overlay in unmirrored video pixels, so it
 * stays on the same physical region of the picture when the display is mirrored.
 */
export function drawPatternBox(
  ctx: CanvasRenderingContext2D,
  view: OverlayView,
  box: PatternBox,
  editing: boolean,
): void {
  const lineWidth = Math.max(2, view.heightPx / 360);
  const handlePx = Math.max(8, view.heightPx / 90);
  const w = box.x2 - box.x1;
  const h = box.y2 - box.y1;
  ctx.lineWidth = lineWidth;
  ctx.strokeStyle = '#6af';
  ctx.fillStyle = 'rgb(102 170 255 / 8%)';
  ctx.fillRect(box.x1, box.y1, w, h);
  ctx.setLineDash([]);
  ctx.strokeRect(box.x1, box.y1, w, h);
  const cx = centerXPx(box);
  ctx.setLineDash([lineWidth * 4, lineWidth * 4]);
  ctx.globalAlpha = 0.6;
  ctx.beginPath();
  ctx.moveTo(cx, box.y1);
  ctx.lineTo(cx, box.y2);
  ctx.stroke();
  ctx.setLineDash([]);
  ctx.globalAlpha = 1;
  if (!editing) return;
  ctx.fillStyle = '#fff';
  const xs = [box.x1, cx, box.x2];
  const ys = [box.y1, (box.y1 + box.y2) / 2, box.y2];
  for (const x of xs) {
    for (const y of ys) {
      if (x === cx && y === ys[1]) continue; // the middle is not a handle
      ctx.fillRect(x - handlePx / 2, y - handlePx / 2, handlePx, handlePx);
      ctx.strokeRect(x - handlePx / 2, y - handlePx / 2, handlePx, handlePx);
    }
  }
}
