/**
 * From frames and measurements to peaks (SPEC 2, 3.1): the tracker and the peak detector, what they
 * are fed (kept to the tracking zone, SPEC 5.2b), how far the rings are off, and the track log of it
 * all. Pure: no DOM, no clock; times are media seconds, positions unmirrored video pixels.
 */
import type { Box, Detection } from '../detect/types';
import { Ema } from '../util/ema';
import { LiveErrorMeter } from './liveError';
import { PeakDetector, peakOptionsForFrame, type Peak } from './peakDetector';
import type { RoiRegion, RoiResult } from './roiSearch';
import { TrackLog, type TrackLogMeta } from './trackLog';
import {
  TrackManager,
  trackerOptionsForFrame,
  type Track,
  type TrackManagerOptions,
} from './trackManager';
import { detectionsInZone, inZone } from './zoneFilter';

export interface TrackingPipelineOptions {
  /** How many balls the player juggles (SPEC 7.1). */
  expectedBalls: number;
  /** Overrides of the tracker's options for the frame size (dev). */
  trackerOptions?: TrackManagerOptions;
  /** Where the tracker listens now, or null for everywhere. */
  zone: () => Box | null;
}

export class TrackingPipeline {
  /** What the tracker saw and decided, for the Save track log button (SPEC 2.8). */
  readonly log = new TrackLog();
  /** Detector boxes and color blobs kept from the tracker for being outside the zone. */
  readonly zoneDropped = { boxes: 0, blobs: 0 };
  /** Share of the color searches that found their ball, and the worker's ms per search. */
  readonly roiHitRate = new Ema(0.1);
  readonly roiWorkerMs = new Ema(0.1);
  private tracker_: TrackManager;
  private peaks = new PeakDetector();
  private ringError_ = new LiveErrorMeter(50);
  private heightPx = 0;
  private frameSec_ = 0;
  private expectedBalls: number;
  private readonly trackerOptions: TrackManagerOptions;
  private readonly zone: () => Box | null;

  constructor({ expectedBalls, trackerOptions = {}, zone }: TrackingPipelineOptions) {
    this.expectedBalls = expectedBalls;
    this.trackerOptions = trackerOptions;
    this.zone = zone;
    this.tracker_ = this.newTracker({ expectedBalls });
  }

  get tracker(): Omit<TrackManager, 'advance' | 'ingest' | 'applyBlob' | 'reset'> {
    return this.tracker_;
  }

  /** How far the rings drawn were from the detector's balls, a few frames later (SPEC 2.5). */
  get ringError(): Pick<LiveErrorMeter, 'meanPx' | 'farFraction'> {
    return this.ringError_;
  }

  /** The frame on screen: the last one given to `frame`. */
  get frameSec(): number {
    return this.frameSec_;
  }

  /** The height of the frames the tracker is set up for, 0 before the first. */
  get frameHeightPx(): number {
    return this.heightPx;
  }

  setExpectedBalls(balls: number): void {
    this.expectedBalls = balls;
    this.tracker_.setExpectedBalls(balls);
  }

  /** A new frame is on screen: moves the tracks to it and returns the peaks found. */
  frame(tSec: number, heightPx: number): Peak[] {
    if (heightPx > 0 && heightPx !== this.heightPx) this.resize(heightPx);
    this.frameSec_ = tSec;
    this.tracker_.advance(tSec);
    const { tracks, gravityPxPerS2 } = this.tracker_;
    this.log.frame(tSec, tracks);
    this.ringError_.record(
      tSec,
      tracks.filter((t) => t.status === 'active'),
    );
    return this.peaks.update(tSec, tracks, gravityPxPerS2);
  }

  /** The detector's balls in the frame at `tSec`, which may be a few frames ago. */
  detections(tSec: number, detections: readonly Detection[]): void {
    const balls = detectionsInZone(this.zoneNow(), detections);
    this.zoneDropped.boxes += detections.length - balls.length;
    this.tracker_.ingest(tSec, balls);
    this.log.detections(
      this.frameSec_,
      tSec,
      detections.map((d) => ({
        ...d.box,
        score: d.score,
        classId: d.classId,
        ...(d.color === undefined
          ? {}
          : { hueDeg: d.color.hueDeg, saturation: d.color.saturation }),
      })),
    );
    this.ringError_.compare(
      tSec,
      balls.map(({ box }) => ({ xPx: (box.x1 + box.x2) / 2, yPx: (box.y1 + box.y2) / 2 })),
    );
  }

  /** The regions of the frame on screen the color search should look at (SPEC 2.5). */
  roiRequests(): RoiRegion[] {
    return this.tracker_.roiRequests();
  }

  /** The color search's answer for the frame at `tSec`. */
  blobs(tSec: number, results: readonly RoiResult[], workerMs: number): void {
    const zone = this.zoneNow();
    for (const { id, blob } of results) {
      this.log.blob(this.frameSec_, tSec, id, blob);
      if (blob === null) continue;
      if (zone !== null && !inZone(zone, blob.xPx, blob.yPx)) this.zoneDropped.blobs++;
      else this.tracker_.applyBlob(id, blob.xPx, blob.yPx, tSec);
    }
    if (results.length > 0)
      this.roiHitRate.add(results.filter((r) => r.blob !== null).length / results.length);
    this.roiWorkerMs.add(workerMs);
  }

  /** The frame at `tSec` comes after a seek or a loop: forgets the tracks, keeps the gravity. */
  discontinuity(tSec: number): void {
    this.forget();
    this.zoneDropped.boxes = this.zoneDropped.blobs = 0;
    this.log.note(tSec, 'discontinuity');
  }

  /** Another source is coming, with another camera setup. The log is kept until it is cleared. */
  reset(): void {
    this.forget();
    this.tracker_.resetGravity();
    this.roiHitRate.reset();
    this.roiWorkerMs.reset();
  }

  /** Puts a note in the log at the frame on screen. */
  note(what: string): void {
    this.log.note(this.frameSec_, what);
  }

  /** The track log so far, ready to be saved. */
  savedLog(meta: Omit<TrackLogMeta, 'heightPx' | 'options'>): ReturnType<TrackLog['toJSON']> {
    const { heightPx } = this;
    this.zoneNow(); // a replay needs the zone, also when nothing was measured since it changed
    return this.log.toJSON({
      ...meta,
      heightPx,
      options: heightPx > 0 ? { ...trackerOptionsForFrame(heightPx), ...this.trackerOptions } : {},
    });
  }

  /** The zone to filter with, noted in the log when it changes. */
  private zoneNow(): Box | null {
    const zone = this.zone();
    this.log.zone(this.frameSec_, zone);
    return zone;
  }

  private forget(): void {
    this.tracker_.reset();
    this.peaks.reset();
    this.ringError_.reset();
  }

  /** Frames of another size: pixel gates and gravity scale with the frame. */
  private resize(heightPx: number): void {
    this.heightPx = heightPx;
    this.ringError_ = new LiveErrorMeter(0.05 * heightPx, { maxPairPx: 0.15 * heightPx });
    this.peaks = new PeakDetector(peakOptionsForFrame(heightPx));
    this.tracker_ = this.newTracker({
      ...trackerOptionsForFrame(heightPx),
      expectedBalls: this.expectedBalls, // only acts with `fullBirthBoost`; off by default
      ...this.trackerOptions,
      firstId: this.tracker_.nextTrackId,
    });
  }

  private newTracker(options: TrackManagerOptions): TrackManager {
    return new TrackManager({
      ...options,
      onEvent: (e) => {
        this.log.event(e);
      },
    });
  }
}

/** The balls that are known for sure: in flight or caught (active), or held (dormant). */
export function confirmedTracks(tracks: readonly Track[]): Track[] {
  return tracks.filter((t) => t.status !== 'tentative');
}
