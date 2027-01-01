/** Sample rounds for the tests of the history storage. */
import type { RoundRecord } from './history';
import type { RoundDetail } from './roundDetail';
import { emptyStats, summarize } from './stats';

export const sampleRecord = (endedAtMs = 1_700_000_000_000): RoundRecord => ({
  endedAtMs,
  durationSec: 60,
  plannedSec: 60,
  points: 10,
  hits: 2,
  throws: 3,
  bestStreak: 2,
});

export const sampleDetail = (): RoundDetail => ({
  throws: [
    {
      tSec: 1,
      segment: 0,
      side: 'left',
      hit: true,
      score: 5,
      xPx: 100,
      yPx: 50,
      upRadii: 0.1,
      outRadii: -0.2,
    },
  ],
  endSec: 60,
  mode: 'points',
  mirrored: true,
  targets: {
    left: { xPx: 100, yPx: 50, radiusPx: 20 },
    right: { xPx: 300, yPx: 50, radiusPx: 20 },
  },
  frame: { widthPx: 640, heightPx: 480 },
  stillUrl: null,
  arcs: [
    {
      peak: {
        trackId: 1,
        classId: 0,
        tSec: 1,
        xPx: 100,
        yPx: 50,
        detectedSec: 1.1,
        rmsPx: 1,
        samples: 5,
      },
      direction: 'ltr',
      points: [{ xPx: 90, yPx: 200 }],
      startSec: 0.5,
      endSec: 1.5,
    },
  ],
  summary: summarize(emptyStats()),
});
