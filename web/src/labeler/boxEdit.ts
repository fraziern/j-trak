import type { Box } from '../detect/types';
import { ballIds, type BallId, type FrameLabel, type LabelBox } from './labels';

/** The ball colors, in the labeler's order (every ball id but 'unknown'). */
const ballColors = ballIds.filter((id) => id !== 'unknown');

/** The original three-ball set. fillMissingColor only reasons about these. */
const trioColors: readonly string[] = ['red', 'green', 'blue'];

/**
 * A model detection with the ball the model named: its color class, or 'unknown' (an unlit
 * ball, or a single-class model).
 */
export type ModelBox = Box & { ball: BallId };

/** Which part of a box a drag grabs. */
export type Handle = 'move' | 'n' | 's' | 'e' | 'w' | 'ne' | 'nw' | 'se' | 'sw';

export interface Hit {
  index: number;
  handle: Handle;
}

/** Smallest box side kept, in video px (a click without a drag makes no box). */
export const minBoxSidePx = 3;

/** Orders corners so x1 < x2 and y1 < y2, and clamps the box to the frame. */
export function normalizeBox(box: LabelBox, widthPx: number, heightPx: number): LabelBox {
  const clamp = (v: number, max: number): number => Math.min(Math.max(v, 0), max);
  return {
    ball: box.ball,
    x1: clamp(Math.min(box.x1, box.x2), widthPx),
    y1: clamp(Math.min(box.y1, box.y2), heightPx),
    x2: clamp(Math.max(box.x1, box.x2), widthPx),
    y2: clamp(Math.max(box.y1, box.y2), heightPx),
  };
}

export function isUsableBox(box: LabelBox): boolean {
  return box.x2 - box.x1 >= minBoxSidePx && box.y2 - box.y1 >= minBoxSidePx;
}

/**
 * Finds what a pointer at (x, y) grabs. Edges and corners within tolPx (video px) win over
 * the interior; the selected box is checked first, then the smallest box containing the
 * point, so a small ball box inside a larger one stays reachable.
 */
export function hitTest(
  boxes: readonly LabelBox[],
  x: number,
  y: number,
  tolPx: number,
  selected: number | null,
): Hit | null {
  const order = boxes.map((_, i) => i);
  order.sort((a, b) => {
    if (a === selected) return -1;
    if (b === selected) return 1;
    return area(boxes[a]) - area(boxes[b]);
  });
  for (const index of order) {
    const handle = handleAt(boxes[index], x, y, tolPx);
    if (handle !== null) return { index, handle };
  }
  return null;
}

function area(box: LabelBox | undefined): number {
  return box === undefined ? 0 : (box.x2 - box.x1) * (box.y2 - box.y1);
}

function handleAt(box: LabelBox | undefined, x: number, y: number, tolPx: number): Handle | null {
  if (box === undefined) return null;
  if (x < box.x1 - tolPx || x > box.x2 + tolPx || y < box.y1 - tolPx || y > box.y2 + tolPx) {
    return null;
  }
  const n = Math.abs(y - box.y1) <= tolPx;
  const s = Math.abs(y - box.y2) <= tolPx;
  const w = Math.abs(x - box.x1) <= tolPx;
  const e = Math.abs(x - box.x2) <= tolPx;
  // On a tiny box both edges are within reach; take the nearer one.
  const ns =
    n && s ? (Math.abs(y - box.y1) <= Math.abs(y - box.y2) ? 'n' : 's') : n ? 'n' : s ? 's' : '';
  const we =
    w && e ? (Math.abs(x - box.x1) <= Math.abs(x - box.x2) ? 'w' : 'e') : w ? 'w' : e ? 'e' : '';
  const name = ns + we;
  if (name === '') {
    const inside = x >= box.x1 && x <= box.x2 && y >= box.y1 && y <= box.y2;
    return inside ? 'move' : null;
  }
  return name as Handle;
}

/** The box after dragging `handle` by (dx, dy) video px from `start`. Corners may cross. */
export function dragBox(
  start: LabelBox,
  handle: Handle,
  dx: number,
  dy: number,
  widthPx: number,
  heightPx: number,
): LabelBox {
  if (handle === 'move') {
    // Keep the size; stop at the frame edges.
    const ddx = Math.min(Math.max(dx, -start.x1), widthPx - start.x2);
    const ddy = Math.min(Math.max(dy, -start.y1), heightPx - start.y2);
    return {
      ...start,
      x1: start.x1 + ddx,
      x2: start.x2 + ddx,
      y1: start.y1 + ddy,
      y2: start.y2 + ddy,
    };
  }
  const box = { ...start };
  if (handle.includes('n')) box.y1 += dy;
  if (handle.includes('s')) box.y2 += dy;
  if (handle.includes('w')) box.x1 += dx;
  if (handle.includes('e')) box.x2 += dx;
  return normalizeBox(box, widthPx, heightPx);
}

/**
 * After a box is deleted from an unaccepted frame: if exactly one box is 'unknown' and the
 * others hold two different colors of the red/green/blue set, it must be the missing one
 * (each color is one ball), so it gets that color. Any other mix, including frames with the
 * other colors (where the missing one can't be known), is returned unchanged.
 */
export function fillMissingColor(boxes: readonly LabelBox[]): LabelBox[] {
  const unknown = boxes.filter((b) => b.ball === 'unknown');
  const colors = new Set(boxes.filter((b) => b.ball !== 'unknown').map((b) => b.ball));
  const missing = trioColors.filter((id) => !colors.has(id));
  const only = missing[0];
  if (
    unknown.length !== 1 ||
    boxes.length !== 3 ||
    colors.size !== 2 ||
    missing.length !== 1 ||
    only === undefined
  ) {
    return [...boxes];
  }
  return boxes.map((b) => (b.ball === 'unknown' ? { ...b, ball: only } : b));
}

/**
 * The clip's ball colors, one entry per ball, sorted (three white balls are
 * ['white', 'white', 'white']). Taken from the accepted frame nearest tSec that has exactly
 * `balls` boxes and no 'unknown' one, so once a full frame is labeled the labeler knows which
 * colors the clip holds. Null while no frame qualifies.
 */
export function clipPalette(
  frames: readonly FrameLabel[],
  tSec: number,
  balls: number,
): BallId[] | null {
  let best: FrameLabel | undefined;
  for (const f of frames) {
    if (f.boxes.length !== balls || f.boxes.some((b) => b.ball === 'unknown')) continue;
    if (best === undefined || Math.abs(f.tSec - tSec) < Math.abs(best.tSec - tSec)) best = f;
  }
  return best === undefined ? null : best.boxes.map((b) => b.ball).sort();
}

/**
 * Where the balls of a clip go, from its accepted boxes: the rectangle around all of them,
 * widened on every side by `marginBalls` times the median box size (the larger side), in video
 * px. Null until `minFrames` accepted frames have boxes, as a few frames don't yet show how
 * high or wide the throws go. Model boxes outside it are not suggested (insideArea).
 */
export function labeledArea(
  frames: readonly FrameLabel[],
  minFrames = 5,
  marginBalls = 1,
): Box | null {
  const withBoxes = frames.filter((f) => f.boxes.length > 0);
  if (withBoxes.length < minFrames) return null;
  const boxes = withBoxes.flatMap((f) => f.boxes);
  const sides = boxes.map((b) => Math.max(b.x2 - b.x1, b.y2 - b.y1)).sort((p, q) => p - q);
  const margin = marginBalls * (sides[Math.floor(sides.length / 2)] ?? 0);
  return {
    x1: Math.min(...boxes.map((b) => b.x1)) - margin,
    y1: Math.min(...boxes.map((b) => b.y1)) - margin,
    x2: Math.max(...boxes.map((b) => b.x2)) + margin,
    y2: Math.max(...boxes.map((b) => b.y2)) + margin,
  };
}

/** The box's center lies in the area. */
export function insideArea(box: Box, area: Box): boolean {
  const cx = (box.x1 + box.x2) / 2;
  const cy = (box.y1 + box.y2) / 2;
  return cx >= area.x1 && cx <= area.x2 && cy >= area.y1 && cy <= area.y2;
}

/** How many balls of each color the palette has left after the given boxes take theirs. */
function paletteLeft(boxes: readonly LabelBox[], palette: readonly BallId[]): Map<BallId, number> {
  const left = new Map<BallId, number>();
  for (const id of palette) left.set(id, (left.get(id) ?? 0) + 1);
  for (const b of boxes) {
    const n = left.get(b.ball) ?? 0;
    if (n > 0) left.set(b.ball, n - 1);
  }
  return left;
}

/**
 * Recolors suggested boxes to fit the clip's palette (clipPalette). In box order, each box
 * whose color the palette still has keeps it; the others ('unknown', a color the clip doesn't
 * have, or one color too many) are misfits. If the colors left over are all one color, the
 * misfits take it, as many as are left (in an all-white clip every box becomes white; in a
 * red/green/blue clip with red and green taken, a 'purple' box becomes blue). With two or more
 * different colors left over, which misfit is which can't be known, so nothing changes.
 */
export function fitPalette(boxes: readonly LabelBox[], palette: readonly BallId[]): LabelBox[] {
  const left = new Map<BallId, number>();
  for (const id of palette) left.set(id, (left.get(id) ?? 0) + 1);
  const fits = boxes.map((b) => {
    const n = left.get(b.ball) ?? 0;
    if (n > 0) left.set(b.ball, n - 1);
    return n > 0;
  });
  const remaining = [...left].filter(([, n]) => n > 0);
  const only = remaining[0];
  if (remaining.length !== 1 || only === undefined) return boxes.map((b) => ({ ...b }));
  const ball = only[0];
  let slots = only[1];
  return boxes.map((b, i) => {
    if (fits[i] || slots === 0) return { ...b };
    slots--;
    return { ...b, ball };
  });
}

/**
 * Model detections with colors the palette rules out set to 'unknown', before they are merged
 * (mergeDetections): a wrong color would keep a detection from matching its ball's box.
 */
export function maskToPalette(
  detected: readonly ModelBox[],
  palette: readonly BallId[],
): ModelBox[] {
  return detected.map((d) => (palette.includes(d.ball) ? { ...d } : { ...d, ball: 'unknown' }));
}

/**
 * The boxes after deleting box i. Frames not yet accepted are recolored: to the clip's palette
 * if it is known (fitPalette), else by fillMissingColor. Accepted frames are edited exactly as
 * asked.
 */
export function removeBox(
  boxes: readonly LabelBox[],
  i: number,
  accepted: boolean,
  palette: readonly BallId[] | null = null,
): LabelBox[] {
  const rest = boxes.filter((_, j) => j !== i);
  if (accepted) return rest;
  return palette === null ? fillMissingColor(rest) : fitPalette(rest, palette);
}

/**
 * The identity for a new box: the first palette color the frame is still short of, if the
 * clip's palette is known; else (or with the palette full) the first color (red, green, blue,
 * purple, ...) not yet in the frame.
 */
export function nextBallId(
  boxes: readonly LabelBox[],
  palette: readonly BallId[] | null = null,
): BallId {
  if (palette !== null) {
    for (const [id, n] of paletteLeft(boxes, palette)) if (n > 0) return id;
  }
  for (const id of ballColors) {
    if (!boxes.some((b) => b.ball === id)) return id;
  }
  return 'unknown';
}

/**
 * Pairs each box of `later` with a box of the same known color in `earlier`, one to one,
 * nearest centers first, so balls of one color (three white ones) each find their own earlier
 * box rather than all taking the first. Returns later index -> earlier box; 'unknown' boxes
 * and boxes without a partner are left out.
 */
function pairSameColor(
  later: readonly LabelBox[],
  earlier: readonly LabelBox[],
): Map<number, LabelBox> {
  const center = (b: LabelBox): [number, number] => [(b.x1 + b.x2) / 2, (b.y1 + b.y2) / 2];
  const pairs: { i: number; j: number; d: number }[] = [];
  later.forEach((p, i) => {
    if (p.ball === 'unknown') return;
    const [px, py] = center(p);
    earlier.forEach((q, j) => {
      if (q.ball !== p.ball) return;
      const [qx, qy] = center(q);
      pairs.push({ i, j, d: Math.hypot(px - qx, py - qy) });
    });
  });
  pairs.sort((p, q) => p.d - q.d);
  const out = new Map<number, LabelBox>();
  const taken = new Set<number>();
  for (const { i, j } of pairs) {
    const q = earlier[j];
    if (out.has(i) || taken.has(j) || q === undefined) continue;
    out.set(i, q);
    taken.add(j);
  }
  return out;
}

/**
 * Suggested boxes for a new frame from the nearest accepted frames before it. With two
 * frames, each ball keeps its velocity (matched by identity, the nearest of a repeated color:
 * pairSameColor; 'unknown' boxes are copied); with one, boxes are copied. Gaps over maxGapSec
 * suggest nothing: the balls have moved on.
 */
export function carryOver(
  prev: readonly FrameLabel[],
  tSec: number,
  widthPx: number,
  heightPx: number,
  maxGapSec = 0.25,
): LabelBox[] {
  const [a, b] = prev;
  if (a === undefined || tSec - a.tSec > maxGapSec || tSec <= a.tSec) return [];
  const earlierOf = b === undefined ? new Map<number, LabelBox>() : pairSameColor(a.boxes, b.boxes);
  return a.boxes
    .map((box, i) => {
      const earlier = earlierOf.get(i);
      if (b === undefined || earlier === undefined || a.tSec <= b.tSec) return { ...box };
      const k = (tSec - a.tSec) / (a.tSec - b.tSec);
      const dx = (box.x1 + box.x2 - earlier.x1 - earlier.x2) / 2;
      const dy = (box.y1 + box.y2 - earlier.y1 - earlier.y2) / 2;
      return dragBox(box, 'move', dx * k, dy * k, widthPx, heightPx);
    })
    .filter(isUsableBox);
}

/** Both identities are known and differ, so they can't be the same ball. */
function conflicting(a: BallId, b: BallId): boolean {
  return a !== 'unknown' && b !== 'unknown' && a !== b;
}

/**
 * Combines model detections with the boxes already on a frame (carried over, or the user's).
 * A matched box moves to its detection's position. Matching is greedy, nearest first (between
 * centers), in three passes, each over the boxes and detections still unmatched:
 * 1. A box and a detection of the same known color, within maxJumpPx. The model's color
 *    outranks distance, so a box can move onto a neighbor's spot if that ball is its color,
 *    or onto a same-colored false positive within the cap (every suggestion is checked).
 * 2. Within the box's reach (twice its larger side, at least minReachPx).
 * 3. Within maxJumpPx: a fast ball can outrun a carried-over guess, and a stale box plus a
 *    duplicate model box is worse. In passes 1 and 3, the cap keeps a false positive
 *    farther away from taking a missed ball's identity.
 * A box and a detection with different known colors never match. Boxes left unmatched stay
 * as they are (the model may have missed a ball); detections left over are appended as new
 * boxes. Colors: a known box keeps its own. A matched 'unknown' box (in box order), then each
 * new box (in detection order, which is by score), takes the model's color unless a box on
 * the frame already has it, else 'unknown': each color is one ball. Existing boxes keep
 * their indices.
 */
export function mergeDetections(
  current: readonly LabelBox[],
  detected: readonly ModelBox[],
  maxJumpPx: number,
  minReachPx = 60,
): LabelBox[] {
  const center = (b: Box): [number, number] => [(b.x1 + b.x2) / 2, (b.y1 + b.y2) / 2];
  const matchOf = new Map<number, number>(); // current index -> detection index
  const claimed = new Set<number>();
  /** Matches unmatched pairs within maxPx(box), nearest first, among those `allowed`. */
  const pass = (
    maxPx: (box: LabelBox) => number,
    allowed: (box: LabelBox, det: ModelBox) => boolean,
  ): void => {
    const pairs: { i: number; j: number; d: number }[] = [];
    current.forEach((box, i) => {
      if (matchOf.has(i)) return;
      const [cx, cy] = center(box);
      detected.forEach((det, j) => {
        if (claimed.has(j) || conflicting(box.ball, det.ball) || !allowed(box, det)) return;
        const [dx, dy] = center(det);
        const d = Math.hypot(dx - cx, dy - cy);
        if (d <= maxPx(box)) pairs.push({ i, j, d });
      });
    });
    pairs.sort((p, q) => p.d - q.d);
    for (const { i, j } of pairs) {
      if (matchOf.has(i) || claimed.has(j)) continue;
      matchOf.set(i, j);
      claimed.add(j);
    }
  };
  const anyPair = (): boolean => true;
  pass(
    () => maxJumpPx,
    (box, det) => box.ball !== 'unknown' && box.ball === det.ball,
  );
  pass((box) => Math.max(minReachPx, 2 * Math.max(box.x2 - box.x1, box.y2 - box.y1)), anyPair);
  pass(() => maxJumpPx, anyPair);
  const used = new Set<BallId>(current.map((box) => box.ball));
  const colorFor = (ball: BallId): BallId => {
    if (ball === 'unknown' || used.has(ball)) return 'unknown';
    used.add(ball);
    return ball;
  };
  const merged = current.map((box, i) => {
    const det = detected[matchOf.get(i) ?? -1];
    return det === undefined
      ? { ...box }
      : {
          ball: box.ball === 'unknown' ? colorFor(det.ball) : box.ball,
          x1: det.x1,
          y1: det.y1,
          x2: det.x2,
          y2: det.y2,
        };
  });
  detected.forEach((det, j) => {
    if (!claimed.has(j))
      merged.push({ ball: colorFor(det.ball), x1: det.x1, y1: det.y1, x2: det.x2, y2: det.y2 });
  });
  return merged;
}
