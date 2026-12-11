import { screenDirection, type ArcDirection, type FadingArc } from '../game/throwArcs';
import { smoothPath } from '../game/trailShape';
import type { OverlayView } from './videoCanvas';

/**
 * One color for each way an arc travels across the picture as the player sees it, chosen to stay
 * clear of the ball and result colors: left to right is cyan, right to left orange.
 */
export const directionColors: Record<ArcDirection, string> = {
  ltr: '#22d3ee', // cyan
  rtl: '#fb923c', // orange
};

/**
 * Draws the visible arcs (SPEC 8.1): each recent arc as one thin smooth curve in the color of its
 * direction, over a darker line so it reads on any background, fading as it ages. A VideoCanvas
 * overlay in unmirrored video pixels; the canvas clips whatever lies above the frame.
 */
export function drawThrowArcs(
  ctx: CanvasRenderingContext2D,
  view: OverlayView,
  arcs: readonly FadingArc[],
): void {
  if (arcs.length === 0) return;
  const widthPx = Math.max(2.5, view.heightPx / 360);
  ctx.lineCap = 'round';
  ctx.lineJoin = 'round';
  for (const { arc, alpha } of arcs) {
    const path = smoothPath(arc.points, 3);
    const first = path[0];
    if (first === undefined) continue;
    ctx.beginPath();
    ctx.moveTo(first.xPx, first.yPx);
    for (const p of path) ctx.lineTo(p.xPx, p.yPx);
    ctx.globalAlpha = 0.35 * alpha;
    ctx.strokeStyle = '#000';
    ctx.lineWidth = widthPx + 2;
    ctx.stroke();
    ctx.globalAlpha = 0.8 * alpha;
    ctx.strokeStyle = directionColors[screenDirection(arc.direction, view.mirrored)];
    ctx.lineWidth = widthPx;
    ctx.stroke();
  }
  ctx.globalAlpha = 1;
}
