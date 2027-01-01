/** How close to a window edge the pointer must be to bring that edge's controls in, in CSS px. */
export const edgeZonePx = 32;

export interface NearEdges {
  /** In the strip along the left edge: the settings drawer's. */
  left: boolean;
  /** In the strip along the bottom edge: the playback bar's. */
  bottom: boolean;
}

/** Which edge strips the pointer at (xPx, yPx) is in, for a window of widthPx by heightPx. */
export function nearEdges(
  xPx: number,
  yPx: number,
  widthPx: number,
  heightPx: number,
  zonePx = edgeZonePx,
): NearEdges {
  return { left: xPx <= zonePx, bottom: yPx >= heightPx - zonePx && widthPx > 0 };
}
