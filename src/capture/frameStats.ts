import { median } from '../util/median';

export interface FrameSample {
  /** Wall-clock time the frame callback ran (performance.now() / rVFC `now`), ms. */
  nowMs: number;
  /** Presentation timestamp of the frame in the media timeline, seconds. */
  mediaTimeSec: number;
  /** rVFC `presentedFrames`: frames the compositor has presented so far. */
  presentedFrames: number;
  /** video.playbackRate. Above 1 the compositor skips frames by design, so clip fps can't be measured. */
  playbackRate: number;
  /** True after a seek / loop / large jump: deltas across it are meaningless. */
  discontinuity: boolean;
}

export interface FrameStatsSnapshot {
  /** Frame callbacks per wall-clock second (scales with playback rate). */
  captureFps: number;
  /**
   * The clip's own frame rate from media-time deltas (independent of playback rate ≤ 1).
   * Only measured at playback rate ≤ 1; keeps the last value while faster.
   */
  clipFps: number;
  /** Frames presented that the callback never saw, since the last reset. */
  missedFrames: number;
}

/**
 * Rolling frame-rate and missed-frame statistics. Pure: no DOM or clock access,
 * so it can be unit-tested and replayed.
 */
export class FrameStats {
  private readonly wallTimesMs: number[] = [];
  private readonly mediaDeltasSec: number[] = [];
  private lastSample: FrameSample | null = null;
  private missedFrames = 0;

  /**
   * @param windowMs wall-clock window for captureFps
   * @param maxDeltas number of recent media-time deltas used for clipFps (median)
   */
  constructor(
    private readonly windowMs = 1000,
    private readonly maxDeltas = 120,
  ) {}

  reset(): void {
    this.wallTimesMs.length = 0;
    this.mediaDeltasSec.length = 0;
    this.lastSample = null;
    this.missedFrames = 0;
  }

  add(sample: FrameSample): void {
    const last = this.lastSample;
    if (sample.discontinuity || last === null) {
      // Restart the capture window; drops can't be judged across a seek. Clip-fps deltas
      // stay valid (same clip), so keep them. (Seeks are counted by DiscontinuityDetector.)
      this.wallTimesMs.length = 0;
    } else {
      const missed = sample.presentedFrames - last.presentedFrames - 1;
      if (missed > 0) this.missedFrames += missed;
      const deltaSec = sample.mediaTimeSec - last.mediaTimeSec;
      // Above 1x the display can't show every frame: media time steps by several frames
      // per presented frame, and that's playback, not a property of the clip.
      if (deltaSec > 0 && sample.playbackRate <= 1) {
        // A missed callback spans several frames; dividing keeps the per-frame delta.
        const framesSpanned = Math.max(1, sample.presentedFrames - last.presentedFrames);
        this.mediaDeltasSec.push(deltaSec / framesSpanned);
        if (this.mediaDeltasSec.length > this.maxDeltas) this.mediaDeltasSec.shift();
      }
    }
    this.wallTimesMs.push(sample.nowMs);
    while (
      this.wallTimesMs.length > 0 &&
      (this.wallTimesMs[0] ?? sample.nowMs) < sample.nowMs - this.windowMs
    ) {
      this.wallTimesMs.shift();
    }
    this.lastSample = sample;
  }

  /**
   * Restart the capture-fps window, e.g. on resume after a pause, so the paused gap
   * doesn't drag the rate down. Missed-frame and clip-fps history are kept.
   */
  restartCaptureWindow(): void {
    this.wallTimesMs.length = 0;
  }

  snapshot(): FrameStatsSnapshot {
    return {
      captureFps: this.captureFps(),
      clipFps: this.clipFps(),
      missedFrames: this.missedFrames,
    };
  }

  private captureFps(): number {
    const n = this.wallTimesMs.length;
    const first = this.wallTimesMs[0];
    const last = this.wallTimesMs[n - 1];
    if (n < 2 || first === undefined || last === undefined || last <= first) return 0;
    return ((n - 1) * 1000) / (last - first);
  }

  private clipFps(): number {
    if (this.mediaDeltasSec.length === 0) return 0;
    const medianSec = median(this.mediaDeltasSec);
    return medianSec > 0 ? 1 / medianSec : 0;
  }
}
