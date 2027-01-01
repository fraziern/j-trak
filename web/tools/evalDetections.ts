/**
 * Ball detection recall and precision of a saved track log, against the labeler's hand-checked
 * boxes for the clip (fixtures-private/labels/<clip>.json). The detector results in the log
 * (`d` records) are the app's own, so this scores the model, backend and pre-processing as they
 * ran live. Labels cover only some frames of a clip (see the labeler), so this is a sample.
 *
 *   npm run eval:detections -- <track-log.json> [labels.json]
 *
 * Recall counts a ball found when a box overlaps it with IoU >= 0.5 (any class); color is scored
 * separately. Frames the detector did not run on (it skips frames) are left out of
 * recall and precision (the coverage line says how many that is). A log recorded with a slower
 * playback (`live:round --rate 0.25`) has a result on nearly every labeled frame. Compared with the previous run
 * on the same clip (kept in fixtures-private/eval/detections-<clip>.json).
 */
import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import path from 'node:path';
import { describeLogDetector } from './logInfo.ts';
import { ballCountOfClip, checkLabels, labelCheckLines } from '../src/labeler/labelCheck.ts';
import type { TrackLogMeta } from '../src/track/trackLog.ts';
import {
  evaluateDetections,
  type DetectionEval,
  type LabeledFrame,
  type LoggedDetection,
} from './detectionEval.ts';
import { argPath, fixturesDir } from './repoPaths.ts';

const args = process.argv.slice(2).filter((a) => a !== '--');
const [logFile, labelsArg] = args;
if (logFile === undefined)
  throw new Error('usage: evalDetections.ts <track-log.json> [labels.json]');

interface LogRecord {
  k: string;
  t?: number;
  boxes?: number[][];
  cls?: number[];
}
const log = JSON.parse(readFileSync(argPath(logFile), 'utf8')) as {
  meta: Partial<TrackLogMeta>;
  records: LogRecord[];
};
const clipName = log.meta.clip;
if (typeof clipName !== 'string') {
  throw new Error('The track log names no clip: record it from a clip, not the camera');
}
const stem = clipName.replace(/\.[^.]+$/, '');
const labelsFile = argPath(labelsArg ?? path.join(fixturesDir, 'labels', `${stem}.json`));
if (!existsSync(labelsFile)) {
  throw new Error(`No labels at ${labelsFile}: label the clip with /labeler.html first`);
}
const labels = (JSON.parse(readFileSync(labelsFile, 'utf8')) as { frames: LabeledFrame[] }).frames;
for (const line of labelCheckLines(checkLabels(labels, ballCountOfClip(clipName))))
  console.log(line);

const detections: LoggedDetection[] = [];
const frameTimes: number[] = [];
for (const r of log.records) {
  if (r.k === 'f' && r.t !== undefined) frameTimes.push(r.t);
  else if (r.k === 'd' && r.t !== undefined && r.boxes !== undefined) {
    detections.push({ tSec: r.t, boxes: r.boxes, ...(r.cls === undefined ? {} : { cls: r.cls }) });
  }
}
if (detections.length === 0) throw new Error('The log has no detector results (d records)');
// Half a frame: a labeled frame and a detector result are the same frame if their times round alike.
const gaps = frameTimes
  .slice(1)
  .map((t, i) => t - (frameTimes[i] ?? t))
  .filter((g) => g > 0)
  .sort((a, b) => a - b);
const frameSec = gaps[Math.floor(gaps.length / 2)] ?? 1 / 30;
const result = evaluateDetections(labels, detections, frameSec / 2);

const pct = (a: number, b: number): string => (b > 0 ? `${((100 * a) / b).toFixed(1)}%` : '–');
const recallRan = result.matched / Math.max(1, result.labeledBallsOnDetectedFrames);
const precision = result.matched / Math.max(1, result.boxes);

const evalFile = path.join(fixturesDir, 'eval', `detections-${stem}.json`);
const previous = existsSync(evalFile)
  ? (JSON.parse(readFileSync(evalFile, 'utf8')) as {
      log: string;
      result: DetectionEval;
    })
  : null;
const delta = (now: number, before: number | undefined, higherIsBetter = true): string => {
  if (before === undefined || Math.abs(now - before) < 0.0005) return '';
  const d = now - before;
  return `   (${d > 0 ? '+' : ''}${(100 * d).toFixed(1)} pts, ${d > 0 === higherIsBetter ? 'better' : 'worse'})`;
};
const same = previous !== null && previous.result.labeledFrames === result.labeledFrames;
const prevRecall = same
  ? previous.result.matched / Math.max(1, previous.result.labeledBallsOnDetectedFrames)
  : undefined;
const prevPrecision = same
  ? previous.result.matched / Math.max(1, previous.result.boxes)
  : undefined;

console.log(`${clipName}: ${path.basename(logFile)}`);
console.log(describeLogDetector(log.meta));
console.log(
  previous === null
    ? 'no previous run'
    : same
      ? `compared with the previous run (${previous.log})`
      : `not compared with the previous run (${previous.log}): different labels`,
);
console.log(
  `labeled frames        ${String(result.labeledFrames)}   (the detector ran on ${String(result.detectedFrames)})`,
);
console.log(
  `recall                     ${pct(result.matched, result.labeledBallsOnDetectedFrames)}  ${String(result.matched)} of ${String(result.labeledBallsOnDetectedFrames)} balls${delta(recallRan, prevRecall)}`,
);
console.log(
  `coverage                   ${pct(result.detectedFrames, result.labeledFrames)}  of labeled frames had a detector result${result.detectedFrames < result.labeledFrames / 2 ? ' (low: play the clip slower, live:round --rate 0.25)' : ''}`,
);
console.log(
  `precision                  ${pct(result.matched, result.boxes)}  ${String(result.falseBoxes.length)} false boxes of ${String(result.boxes)}${delta(precision, prevPrecision)}`,
);
console.log(
  `color named right          ${pct(result.colorRight, result.colored)}  of ${String(result.colored)} red/green/blue balls found`,
);
console.log(`median center error        ${result.medianCenterErrorPx.toFixed(1)} px`);
if (result.missed.length > 0)
  console.log(
    `missed (s): ${result.missed
      .slice(0, 20)
      .map((m) => `${m.tSec.toFixed(2)} ${m.ball}`)
      .join(', ')}${result.missed.length > 20 ? ` … ${String(result.missed.length)} in all` : ''}`,
  );
if (result.falseBoxes.length > 0)
  console.log(
    `false boxes (s, x, y): ${result.falseBoxes
      .slice(0, 12)
      .map((f) => `${f.tSec.toFixed(2)} (${f.xPx.toFixed(0)}, ${f.yPx.toFixed(0)})`)
      .join(
        '; ',
      )}${result.falseBoxes.length > 12 ? ` … ${String(result.falseBoxes.length)} in all` : ''}`,
  );
mkdirSync(path.dirname(evalFile), { recursive: true });
writeFileSync(evalFile, JSON.stringify({ log: path.basename(logFile), result }, null, 2));
