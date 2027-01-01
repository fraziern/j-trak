/**
 * Display-only mirroring. All data lives in unmirrored video pixels; only drawing (and,
 * later, pointer input) goes through these helpers. Mirroring is its own inverse, so the
 * same function maps video→display and display→video.
 */

/** Canvas transform [a, b, c, d, e, f] that draws unmirrored video coords mirrored if asked. */
export function mirrorTransform(
  widthPx: number,
  mirrored: boolean,
): [number, number, number, number, number, number] {
  return mirrored ? [-1, 0, 0, 1, widthPx, 0] : [1, 0, 0, 1, 0, 0];
}

/** Flips an x coordinate across the frame when mirrored (video↔display, same both ways). */
export function mirrorX(xPx: number, widthPx: number, mirrored: boolean): number {
  return mirrored ? widthPx - xPx : xPx;
}
