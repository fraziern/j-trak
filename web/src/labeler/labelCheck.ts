/**
 * A check of a clip's labels before they are used to score anything: `unknown` boxes (an unlit LED
 * ball, or a box that was never given its color) and frames with more boxes than the clip has
 * balls (a stray or double box). Pure. The evaluation tools print the result so it is never
 * missed (CLAUDE.md); training/label_check.py is the same check for the Python tools.
 */

/** The clip's ball count from its name (`..._M1_plain_4b_01.mp4` is 4); `fallback` without one. */
export function ballCountOfClip(clip: string, fallback = 3): number {
  const n = Number(/_(\d)b_/.exec(clip)?.[1]);
  return n >= 1 ? n : fallback;
}

export interface CheckedFrame {
  tSec: number;
  boxes: readonly { ball: string }[];
}

export interface LabelCheck {
  /** The ball count the frames were checked against. */
  balls: number;
  frames: number;
  unknownBoxes: number;
  /** Times of the frames that have an `unknown` box. */
  unknownFramesSec: number[];
  /** Frames with more than `balls` boxes. */
  overFrames: { tSec: number; boxes: number }[];
}

export function checkLabels(frames: readonly CheckedFrame[], balls: number): LabelCheck {
  const out: LabelCheck = {
    balls,
    frames: frames.length,
    unknownBoxes: 0,
    unknownFramesSec: [],
    overFrames: [],
  };
  for (const f of frames) {
    const unknown = f.boxes.filter((b) => b.ball === 'unknown').length;
    if (unknown > 0) {
      out.unknownBoxes += unknown;
      out.unknownFramesSec.push(f.tSec);
    }
    if (f.boxes.length > balls) out.overFrames.push({ tSec: f.tSec, boxes: f.boxes.length });
  }
  return out;
}

const listed = 8;
const at = (times: readonly string[]): string =>
  `${times.slice(0, listed).join(', ')}${times.length > listed ? ', ...' : ''}`;

/** The lines to print: one per problem, or a single line saying the labels are clean. */
export function labelCheckLines(check: LabelCheck): string[] {
  const lines: string[] = [];
  if (check.unknownBoxes > 0) {
    lines.push(
      `label check: ${String(check.unknownBoxes)} unknown box(es) in ${String(check.unknownFramesSec.length)} frame(s), at ${at(check.unknownFramesSec.map((t) => `${t.toFixed(2)} s`))}`,
    );
  }
  if (check.overFrames.length > 0) {
    lines.push(
      `label check: ${String(check.overFrames.length)} frame(s) with more than ${String(check.balls)} boxes, at ${at(check.overFrames.map((f) => `${f.tSec.toFixed(2)} s (${String(f.boxes)})`))}`,
    );
  }
  if (lines.length === 0) {
    lines.push(
      `label check: ok, no unknown boxes and no frame with more than ${String(check.balls)} boxes (${String(check.frames)} frames)`,
    );
  }
  return lines;
}
