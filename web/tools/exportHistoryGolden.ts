/**
 * Writes `shared/golden/history-export.json`: a history export file made by the web app's own code (`serializeExport`),
 * which the Kotlin tests read to check that the Android app imports it, and writes it back unchanged
 * (Android SPEC N7). Run: `npx vite-node tools/exportHistoryGolden.ts`.
 */
import { writeFileSync } from 'node:fs';
import { serializeExport } from '../src/game/roundDetail';
import { sampleDetail, sampleRecord } from '../src/game/testRounds';

const full = {
  ...sampleRecord(1_700_000_000_000),
  metronome: { bpm: 120, onTempo: 2, fast: 1, slow: 0 },
  balls: 4,
  pattern: '552',
  analysis: {
    spreadTargetRadii: 0.8,
    spreadOwnRadii: 1.25,
    heightSdRadii: 0.4,
    widthSdRadii: null,
    drops: 1,
    dropsPerMin: 1,
    longestRun: 2,
    meanRun: 1.5,
    bpm: 118.5,
    bpmSdPct: null,
    activeFrac: 0.9,
    accuracyChange: -0.1,
    spreadChange: 0.05,
  },
};
const detail = { ...sampleDetail(), stillUrl: 'data:image/jpeg;base64,AAAA', metronomeBpm: 120 };

const text = serializeExport([
  { record: full, detail },
  { record: sampleRecord(1_700_000_100_000), detail: null },
  {
    record: { ...sampleRecord(1_700_000_200_000), app: 'android' as const },
    detail: sampleDetail(),
  },
]);
writeFileSync(new URL('../../shared/golden/history-export.json', import.meta.url), text + '\n');
