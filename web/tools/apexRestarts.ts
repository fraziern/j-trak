/**
 * Dev tool: for each hand-marked apex of a clip, how long before it did the nearest track's filter
 * last restart (and why), split by whether the live pipeline reported that peak. Tests the
 * hypothesis in docs/archive/peak-improvement-plan.md: a missed peak has a restart just before the apex.
 *
 *   npx vite-node tools/apexRestarts.ts -- <track-log.json> [more logs]
 */
import { readFileSync } from 'node:fs';
import path from 'node:path';
import { defaultMatchOptions, evaluatePeaks, type FoundPeak } from '../src/peaks/peakEval';
import { parsePeaks } from '../src/peaks/peakLabels';
import { argPath, fixturesDir } from './repoPaths.ts';

interface Rec {
  k: string;
  t?: number;
  id?: number;
  x?: number;
  y?: number;
  res?: string;
  kind?: string;
  cause?: string;
  tSec?: number;
  boxes?: number[][];
  tracks?: number[][];
}
interface Row {
  logName: string;
  tSec: number;
  found: boolean;
  lastKind: string;
  lastDt: number;
  detIn05: number;
  blobIn05: number;
}
const rows: Row[] = [];
for (const file of process.argv.slice(2).filter((a) => a !== '--')) {
  const log = JSON.parse(readFileSync(argPath(file), 'utf8')) as {
    meta: { clip: string };
    records: Rec[];
  };
  const stem = log.meta.clip.replace(/\.[^.]+$/, '');
  const truth = parsePeaks(
    JSON.parse(readFileSync(path.join(fixturesDir, 'peaks', `${stem}.json`), 'utf8')),
  );
  const sizes: number[] = [];
  const peaks: FoundPeak[] = [];
  const frames: Rec[] = [];
  const restarts: Rec[] = [];
  for (const r of log.records) {
    if (r.k === 'd')
      for (const b of r.boxes ?? [])
        sizes.push(Math.max((b[2] ?? 0) - (b[0] ?? 0), (b[3] ?? 0) - (b[1] ?? 0)));
    else if (r.k === 'p' && r.t !== undefined && r.x !== undefined && r.y !== undefined)
      peaks.push({ tSec: r.t, xPx: r.x, yPx: r.y, outcome: r.res ?? '' });
    else if (r.k === 'f') frames.push(r);
    else if (r.k === 'e' && r.kind === 'restart') restarts.push(r);
  }
  sizes.sort((a, b) => a - b);
  const diameterPx = sizes[Math.floor(sizes.length / 2)] ?? 0;
  const result = evaluatePeaks(truth.peaks, peaks, defaultMatchOptions(diameterPx));
  const missed = new Set(result.missed.map((m) => m.tSec));
  for (const label of truth.peaks) {
    if (label.tSec < result.fromSec || label.tSec > result.toSec) continue;
    // The live track nearest the mark, in the frame at the mark.
    let frame: Rec | undefined;
    for (const f of frames)
      if (
        frame === undefined ||
        Math.abs((f.t ?? 0) - label.tSec) < Math.abs((frame.t ?? 0) - label.tSec)
      )
        frame = f;
    let id = -1;
    let bestD = Infinity;
    for (const t of frame?.tracks ?? []) {
      const d = Math.hypot((t[1] ?? 0) - label.xPx, (t[2] ?? 0) - label.yPx);
      if (d < bestD) {
        bestD = d;
        id = t[0] ?? -1;
      }
    }
    const mine = restarts.filter((e) => e.id === id && (e.tSec ?? 0) <= label.tSec + 0.05);
    const near = mine.filter((e) => (e.tSec ?? 0) >= label.tSec - 0.5);
    const last = mine[mine.length - 1];
    rows.push({
      logName: path.basename(file).slice(-16, -5),
      tSec: label.tSec,
      found: !missed.has(label.tSec),
      lastKind: last?.cause ?? 'none',
      lastDt: last === undefined ? 9 : label.tSec - (last.tSec ?? 0),
      detIn05: near.filter(
        (e) => e.cause === 'detection' || e.cause === 'speed' || e.cause === 'dormant',
      ).length,
      blobIn05: near.filter((e) => e.cause === 'blob').length,
    });
  }
}
const med = (a: number[]): number => [...a].sort((x, y) => x - y)[Math.floor(a.length / 2)] ?? NaN;
for (const found of [true, false]) {
  const g = rows.filter((r) => r.found === found);
  const close = (dt: number): string =>
    `${((100 * g.filter((r) => r.lastDt < dt).length) / g.length).toFixed(0)}%`;
  console.log(
    `${found ? 'found ' : 'missed'} n=${String(g.length)}  median dt to last restart ${med(g.map((r) => r.lastDt)).toFixed(2)} s; ` +
      `restart <0.1 s before apex ${close(0.1)}, <0.15 s ${close(0.15)}, <0.25 s ${close(0.25)}; ` +
      `restarts in 0.5 s: detector-type ${(g.reduce((s, r) => s + r.detIn05, 0) / g.length).toFixed(2)}, blob ${(g.reduce((s, r) => s + r.blobIn05, 0) / g.length).toFixed(2)}`,
  );
  const byCause = new Map<string, number>();
  for (const r of g.filter((r) => r.lastDt < 0.15))
    byCause.set(r.lastKind, (byCause.get(r.lastKind) ?? 0) + 1);
  console.log(
    '   cause of a restart <0.15 s before:',
    [...byCause].map(([k, v]) => `${k} ${String(v)}`).join(', ') || 'none',
  );
}
