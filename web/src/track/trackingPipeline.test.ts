import { describe, expect, it } from 'vitest';
import { generateCascade, observe } from '../../test/synth/cascade';
import type { Box } from '../detect/types';
import type { Peak } from './peakDetector';
import { TrackingPipeline } from './trackingPipeline';

const cascade = generateCascade({ durationSec: 8, fps: 60 });
const boxes = observe(cascade.frames, { noiseSigmaPx: 0, dropProb: 0, seed: 1 });
const everywhere: Box = { x1: -1e4, y1: -1e4, x2: 1e4, y2: 1e4 };
const nowhere: Box = { x1: -2, y1: -2, x2: -1, y2: -1 };

/** Feeds the cascade through, each frame's boxes right after it. */
function play(pipeline: TrackingPipeline, heightPx = 0): Peak[] {
  return cascade.frames.flatMap(({ tSec }, i) => {
    const peaks = pipeline.frame(tSec, heightPx);
    pipeline.detections(tSec, boxes[i] ?? []);
    return peaks;
  });
}

const setup = (zone: () => Box | null = () => null): TrackingPipeline =>
  new TrackingPipeline({ expectedBalls: 3, zone });
const kinds = (pipeline: TrackingPipeline, kind: string) =>
  pipeline.savedLog({ clip: 'x', widthPx: 640 }).records.filter((r) => r.k === kind);

describe('TrackingPipeline', () => {
  it('finds the peaks of a cascade, and logs what it saw', () => {
    const pipeline = setup();
    const peaks = play(pipeline);
    const inside = cascade.peaks.filter((p) => p.tSec > 2 && p.tSec < 7);
    for (const { tSec } of inside)
      expect(peaks.filter((p) => Math.abs(p.tSec - tSec) < 0.05)).toHaveLength(1);
    expect(kinds(pipeline, 'f')).toHaveLength(cascade.frames.length);
    expect(kinds(pipeline, 'd')).toHaveLength(cascade.frames.length);
    expect(pipeline.frameSec).toBe(cascade.frames.at(-1)?.tSec);
    expect(pipeline.ringError.meanPx).toBeLessThan(20);
  });

  it('keeps boxes outside the zone from the tracker, but not from the log', () => {
    const pipeline = setup(() => nowhere);
    expect(play(pipeline)).toEqual([]);
    expect(pipeline.tracker.tracks).toEqual([]);
    expect(pipeline.zoneDropped.boxes).toBe(boxes.flat().length);
    expect(kinds(pipeline, 'd')[0]).toMatchObject({ boxes: expect.any(Array) as number[][] });
    expect(kinds(pipeline, 'z')).toHaveLength(1);
  });

  it('counts the blobs it drops, and the searches that found their ball', () => {
    let zone: Box = everywhere;
    const pipeline = setup(() => zone);
    play(pipeline);
    const blob = { xPx: 100, yPx: 100, pixels: 20 };
    pipeline.blobs(pipeline.frameSec, [{ id: 1, blob }], 3);
    expect(pipeline.zoneDropped.blobs).toBe(0);
    expect(pipeline.roiHitRate.value).toBe(1);
    expect(pipeline.roiWorkerMs.value).toBe(3);
    zone = nowhere;
    pipeline.blobs(pipeline.frameSec, [{ id: 1, blob }], 3);
    expect(pipeline.zoneDropped.blobs).toBe(1);
    pipeline.blobs(pipeline.frameSec, [{ id: 1, blob: null }], 3);
    expect(pipeline.zoneDropped.blobs).toBe(1);
    expect(pipeline.roiHitRate.value).toBeLessThan(1);
    expect(kinds(pipeline, 'b')).toHaveLength(3);
  });

  it('forgets the tracks at a seek, and its counts, but goes on with new IDs', () => {
    const pipeline = setup(() => everywhere);
    play(pipeline);
    const { nextTrackId } = pipeline.tracker;
    pipeline.zoneDropped.boxes = 5;
    pipeline.discontinuity(0);
    expect(pipeline.tracker.tracks).toEqual([]);
    expect(pipeline.tracker.nextTrackId).toBe(nextTrackId);
    expect(pipeline.zoneDropped.boxes).toBe(0);
    expect(pipeline.ringError.meanPx).toBeNaN();
    expect(kinds(pipeline, 'n')).toEqual([{ k: 'n', t: 0, what: 'discontinuity' }]);
  });

  it('sets itself up for the frame size, without reusing an ID', () => {
    const pipeline = setup();
    expect(pipeline.savedLog({ clip: 'x', widthPx: 0 }).meta).toMatchObject({
      heightPx: 0,
      options: {},
    });
    play(pipeline, 480);
    const { nextTrackId } = pipeline.tracker;
    expect(nextTrackId).toBeGreaterThan(1);
    pipeline.frame(100, 1080);
    expect(pipeline.frameHeightPx).toBe(1080);
    expect(pipeline.tracker.nextTrackId).toBe(nextTrackId);
    expect(pipeline.tracker.gravityPxPerS2).toBe(10 * 1080);
    expect(pipeline.savedLog({ clip: 'x', widthPx: 0 }).meta.heightPx).toBe(1080);
  });

  it('starts the gravity over for another source', () => {
    const frameHeightPx = 480;
    const trackerOptions = { filter: { gPxPerS2: 3000 } }; // near the cascade's 2400
    const pipeline = new TrackingPipeline({ expectedBalls: 3, trackerOptions, zone: () => null });
    pipeline.frame(-1, frameHeightPx);
    const { gravityPxPerS2: startG } = pipeline.tracker;
    play(pipeline, frameHeightPx);
    expect(pipeline.tracker.gravityFitCount).toBeGreaterThan(0);
    pipeline.discontinuity(0);
    expect(pipeline.tracker.gravityFitCount).toBeGreaterThan(0);
    pipeline.reset();
    expect(pipeline.tracker.gravityFitCount).toBe(0);
    expect(pipeline.tracker.gravityPxPerS2).toBe(startG);
  });
});
