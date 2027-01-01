/**
 * Ball detection scored against the labeler's hand-checked boxes (the detector results in a saved
 * track log, `d` records). Pure; the CLI is evalDetections.ts. Same rules as training/evaluate.py:
 * IoU >= 0.5, one box per ball whatever its class; color is scored separately.
 */
import { ballColorNames, identityClassIds } from '../src/detect/ballClasses.ts';

export interface LabeledBox {
  ball: string;
  x1: number;
  y1: number;
  x2: number;
  y2: number;
}
export interface LabeledFrame {
  tSec: number;
  boxes: LabeledBox[];
}
export interface LoggedDetection {
  tSec: number;
  /** [x1, y1, x2, y2, score, ...] as the track log stores them. */
  boxes: number[][];
  /** The model's color class per box (0 red, 1 green, 2 blue, 3 unknown, 4 purple, ...), when it has one. */
  cls?: number[];
}

/** A labeled ball's color class id: every identity color of the shared class list (not unknown). */
const colorIds: Readonly<Record<string, number>> = Object.fromEntries(
  identityClassIds.flatMap((id) => {
    const name = ballColorNames[id];
    return name === undefined ? [] : [[name, id] as const];
  }),
);

export const minIou = 0.5;

export function iou(a: readonly number[], b: readonly number[]): number {
  const [ax1 = 0, ay1 = 0, ax2 = 0, ay2 = 0] = a;
  const [bx1 = 0, by1 = 0, bx2 = 0, by2 = 0] = b;
  const w = Math.min(ax2, bx2) - Math.max(ax1, bx1);
  const h = Math.min(ay2, by2) - Math.max(ay1, by1);
  if (!(w > 0) || !(h > 0)) return 0;
  const inter = w * h;
  const union = (ax2 - ax1) * (ay2 - ay1) + (bx2 - bx1) * (by2 - by1) - inter;
  return union > 0 ? inter / union : 0;
}

export interface DetectionEval {
  /** Labeled frames, and how many of them have a detector result within the tolerance. */
  labeledFrames: number;
  detectedFrames: number;
  /** Labeled balls on all labeled frames, and on the frames the detector ran on. */
  labeledBalls: number;
  labeledBallsOnDetectedFrames: number;
  /** Labeled balls found (IoU >= 0.5), and boxes drawn on the frames the detector ran on. */
  matched: number;
  boxes: number;
  /** Boxes on the frames the detector ran on that match no labeled ball. */
  falseBoxes: { tSec: number; xPx: number; yPx: number }[];
  /** Labeled balls missed on those frames. */
  missed: { tSec: number; ball: string }[];
  /** Matched red/green/blue balls: how many had a color class, and how many of those were right. */
  colored: number;
  colorRight: number;
  /** Median distance between a matched box's center and the label's, px. */
  medianCenterErrorPx: number;
}

/**
 * Scores each labeled frame against the detector result nearest in time (within `toleranceSec`;
 * a detector that runs every second frame has no result on half the frames, which are left out
 * of the precision and of "recall on frames it ran on").
 */
export function evaluateDetections(
  labels: readonly LabeledFrame[],
  detections: readonly LoggedDetection[],
  toleranceSec: number,
): DetectionEval {
  const out: DetectionEval = {
    labeledFrames: labels.length,
    detectedFrames: 0,
    labeledBalls: 0,
    labeledBallsOnDetectedFrames: 0,
    matched: 0,
    boxes: 0,
    falseBoxes: [],
    missed: [],
    colored: 0,
    colorRight: 0,
    medianCenterErrorPx: 0,
  };
  const centerErrors: number[] = [];
  for (const frame of labels) {
    out.labeledBalls += frame.boxes.length;
    let nearest: LoggedDetection | undefined;
    for (const d of detections) {
      if (
        nearest === undefined ||
        Math.abs(d.tSec - frame.tSec) < Math.abs(nearest.tSec - frame.tSec)
      )
        nearest = d;
    }
    if (nearest === undefined || Math.abs(nearest.tSec - frame.tSec) > toleranceSec) continue;
    out.detectedFrames++;
    out.labeledBallsOnDetectedFrames += frame.boxes.length;
    out.boxes += nearest.boxes.length;
    // Greedy by overlap: the best pairs first, each box and label used once.
    const pairs: { l: number; b: number; v: number }[] = [];
    frame.boxes.forEach((l, li) => {
      nearest.boxes.forEach((b, bi) => {
        const v = iou([l.x1, l.y1, l.x2, l.y2], b);
        if (v >= minIou) pairs.push({ l: li, b: bi, v });
      });
    });
    pairs.sort((p, q) => q.v - p.v);
    const usedL = new Set<number>();
    const usedB = new Set<number>();
    for (const p of pairs) {
      if (usedL.has(p.l) || usedB.has(p.b)) continue;
      usedL.add(p.l);
      usedB.add(p.b);
      out.matched++;
      const l = frame.boxes[p.l];
      const b = nearest.boxes[p.b];
      if (l === undefined || b === undefined) continue;
      const [bx1 = 0, by1 = 0, bx2 = 0, by2 = 0] = b;
      centerErrors.push(
        Math.hypot((l.x1 + l.x2) / 2 - (bx1 + bx2) / 2, (l.y1 + l.y2) / 2 - (by1 + by2) / 2),
      );
      const want = colorIds[l.ball];
      const got = nearest.cls?.[p.b];
      if (want !== undefined && got !== undefined) {
        out.colored++;
        if (got === want) out.colorRight++;
      }
    }
    frame.boxes.forEach((l, li) => {
      if (!usedL.has(li)) out.missed.push({ tSec: frame.tSec, ball: l.ball });
    });
    nearest.boxes.forEach((b, bi) => {
      if (usedB.has(bi)) return;
      const [x1 = 0, y1 = 0, x2 = 0, y2 = 0] = b;
      out.falseBoxes.push({ tSec: frame.tSec, xPx: (x1 + x2) / 2, yPx: (y1 + y2) / 2 });
    });
  }
  centerErrors.sort((a, b) => a - b);
  out.medianCenterErrorPx = centerErrors[Math.floor(centerErrors.length / 2)] ?? 0;
  return out;
}
