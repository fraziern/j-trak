export interface VideoInfo {
  name: string;
  widthPx: number;
  heightPx: number;
  /** Infinity for a live camera. */
  durationSec: number;
}

/** Rejection reason for a start/load that was replaced or stopped before it finished. */
export class LoadSupersededError extends Error {
  constructor(name: string) {
    super(`Loading "${name}" was superseded.`);
    this.name = 'LoadSupersededError';
  }
}

/**
 * Something that presents frames in a <video> element: a clip file or the live camera.
 * Downstream code (canvas, frame scheduler) only needs the element.
 */
export interface FrameSource {
  readonly kind: 'file' | 'camera';
  readonly video: HTMLVideoElement;
  /**
   * Stops presenting frames and cancels any pending load/start (which then rejects with
   * LoadSupersededError). A clip is paused but stays loaded; the camera is released.
   */
  stop(): void;
}
