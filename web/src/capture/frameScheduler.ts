import { DiscontinuityDetector } from './discontinuityDetector';

export interface FrameEvent {
  /** Callbacks since start(); not the clip's frame number (use mediaTimeSec for time). */
  frameIndex: number;
  /** Presentation timestamp in the media timeline: the time base for all physics. */
  mediaTimeSec: number;
  /** Wall-clock time of the callback (rVFC `now`), ms. For perf stats only, never physics. */
  nowMs: number;
  /** rVFC `presentedFrames`: compositor counter, used to detect missed callbacks. */
  presentedFrames: number;
  /** video.playbackRate at this frame; above 1 the compositor skips frames by design. */
  playbackRate: number;
  widthPx: number;
  heightPx: number;
  /** First frame, or a frame across a seek / loop / large jump: don't diff across it. */
  discontinuity: boolean;
}

type FrameListener = (frame: FrameEvent) => void;

/** Emits one FrameEvent per presented video frame using requestVideoFrameCallback. */
export class FrameScheduler {
  private video: HTMLVideoElement | null = null;
  private callbackId: number | null = null;
  private frameIndex = 0;
  private readonly discontinuities = new DiscontinuityDetector();
  private readonly listeners: FrameListener[] = [];

  /** Seeks plus unannounced jumps since start(); for the HUD. */
  get discontinuityCount(): number {
    return this.discontinuities.eventCount;
  }

  /** All seeks between begin and end (e.g. one slider drag) count as one seek. */
  beginSeekGesture(): void {
    this.discontinuities.beginSeekGesture();
  }

  endSeekGesture(): void {
    this.discontinuities.endSeekGesture();
  }

  onFrame(listener: FrameListener): void {
    this.listeners.push(listener);
  }

  start(video: HTMLVideoElement): void {
    this.stop();
    this.video = video;
    this.frameIndex = 0;
    this.discontinuities.reset();
    video.addEventListener('seeking', this.onSeeking);
    video.addEventListener('seeked', this.onSeeked);
    this.request();
  }

  stop(): void {
    if (this.video !== null) {
      if (this.callbackId !== null) this.video.cancelVideoFrameCallback(this.callbackId);
      this.video.removeEventListener('seeking', this.onSeeking);
      this.video.removeEventListener('seeked', this.onSeeked);
    }
    this.callbackId = null;
    this.video = null;
  }

  private readonly onSeeking = (): void => {
    this.discontinuities.onSeeking();
  };

  private readonly onSeeked = (): void => {
    this.discontinuities.onSeeked();
  };

  private request(): void {
    const video = this.video;
    if (video === null) return;
    this.callbackId = video.requestVideoFrameCallback((nowMs, metadata) => {
      const frame: FrameEvent = {
        frameIndex: this.frameIndex++,
        mediaTimeSec: metadata.mediaTime,
        nowMs,
        presentedFrames: metadata.presentedFrames,
        playbackRate: video.playbackRate,
        widthPx: metadata.width,
        heightPx: metadata.height,
        discontinuity: this.discontinuities.check(metadata.mediaTime),
      };
      // Re-arm first so a throwing listener can't stop the loop (stop() still cancels it).
      this.request();
      for (const listener of this.listeners) listener(frame);
    });
  }
}
