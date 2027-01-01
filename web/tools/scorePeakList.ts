/**
 * Scores a list of peaks (time and position, as `DUMP_PEAKS` of `tools/replayPeaks.ts` writes them, or as the
 * Kotlin replay in `android/core` writes them) against the hand-marked ground truth of the clip of a track log, and
 * optionally compares it with a second list.
 *
 *   npx vite-node tools/scorePeakList.ts -- <track-log.json> <peaks.json> [reference-peaks.json]
 *
 * The score (skipped when the clip has no marks) is `replayPeaks.ts`'s: marks matched, and the error in ball diameters (the median size of the
 * detector's boxes in the log). With a reference, it also prints whether the two lists have the same peaks: the
 * same count, track IDs and classes, and the largest difference in time and position.
 */
import { existsSync, readFileSync } from 'node:fs';
import path from 'node:path';
import { defaultMatchOptions, evaluatePeaks, summarizeEval } from '../src/peaks/peakEval';
import { parsePeaks } from '../src/peaks/peakLabels';
import { argPath, fixturesDir } from './repoPaths.ts';

interface ListedPeak {
  tSec: number;
  xPx: number;
  yPx: number;
  trackId?: number;
  classId?: number;
}

const [logFile, peaksFile, referenceFile] = process.argv.slice(2).filter((a) => a !== '--');
if (logFile === undefined || peaksFile === undefined) {
  throw new Error('usage: scorePeakList.ts <track-log.json> <peaks.json> [reference-peaks.json]');
}
const log = JSON.parse(readFileSync(argPath(logFile), 'utf8')) as {
  meta: { clip: string };
  records: { k: string; boxes?: number[][] }[];
};
const peaks = JSON.parse(readFileSync(argPath(peaksFile), 'utf8')) as ListedPeak[];

const sizes: number[] = [];
for (const r of log.records) {
  if (r.k !== 'd' || r.boxes === undefined) continue;
  for (const b of r.boxes) {
    sizes.push(Math.max((b[2] ?? 0) - (b[0] ?? 0), (b[3] ?? 0) - (b[1] ?? 0)));
  }
}
sizes.sort((a, b) => a - b);
const diameterPx = sizes[Math.floor(sizes.length / 2)] ?? 0;
const stem = log.meta.clip.replace(/\.[^.]+$/, '');
const truthFile = path.join(fixturesDir, 'peaks', `${stem}.json`);
if (existsSync(truthFile)) {
  const truth = parsePeaks(JSON.parse(readFileSync(truthFile, 'utf8')));
  const found = peaks.map((p) => ({ tSec: p.tSec, xPx: p.xPx, yPx: p.yPx, outcome: '' }));
  const result = evaluatePeaks(truth.peaks, found, defaultMatchOptions(diameterPx));
  const summary = summarizeEval(result, diameterPx);
  console.log(JSON.stringify({ peaks: peaks.length, ...summary }));
} else {
  console.log(JSON.stringify({ peaks: peaks.length, note: `no ground truth at ${truthFile}` }));
}

if (referenceFile !== undefined) {
  const reference = JSON.parse(readFileSync(argPath(referenceFile), 'utf8')) as ListedPeak[];
  let maxSec = 0;
  let maxPx = 0;
  let idMismatches = 0;
  const n = Math.min(peaks.length, reference.length);
  for (let i = 0; i < n; i++) {
    const a = peaks[i];
    const b = reference[i];
    if (a === undefined || b === undefined) continue;
    maxSec = Math.max(maxSec, Math.abs(a.tSec - b.tSec));
    maxPx = Math.max(maxPx, Math.hypot(a.xPx - b.xPx, a.yPx - b.yPx));
    if (a.trackId !== b.trackId || a.classId !== b.classId) idMismatches++;
  }
  console.log(
    JSON.stringify({
      compared: { peaks: peaks.length, reference: reference.length },
      sameCount: peaks.length === reference.length,
      maxTimeDiffSec: maxSec,
      maxPositionDiffPx: maxPx,
      trackOrClassMismatches: idMismatches,
    }),
  );
}
