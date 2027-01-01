/**
 * Decides whether a frame follows a break in the media timeline (seek, loop, big jump),
 * so downstream code (stats, tracker) never diffs across it. Pure: fed by the scheduler.
 *
 * A seek is reported for every frame from `seeking` until the first frame after `seeked`.
 * That is deliberately conservative: a pre-seek frame can still arrive after `seeking`,
 * and it must not clear the flag before the first post-seek frame is seen.
 *
 * It also counts discontinuity *events* (each seek, plus jumps with no seek), because
 * counting flagged frames can't work: while paused every seek shows exactly one flagged
 * frame, so consecutive paused seeks would never form a new run.
 */
export class DiscontinuityDetector {
  private seekInProgress = false;
  private pending = true; // the very first frame is a discontinuity
  private lastMediaTimeSec = Number.NEGATIVE_INFINITY;
  private count = 0;
  private gestureActive = false;
  private gestureCounted = false;

  /** @param maxForwardJumpSec a forward step bigger than this is treated as a jump */
  constructor(private readonly maxForwardJumpSec = 0.5) {}

  /** Seeks plus unannounced jumps/loops since the last reset. */
  get eventCount(): number {
    return this.count;
  }

  reset(): void {
    this.count = 0;
    this.seekInProgress = false;
    this.pending = true;
    this.lastMediaTimeSec = Number.NEGATIVE_INFINITY;
    this.gestureActive = false;
    this.gestureCounted = false;
  }

  /**
   * A user gesture (slider drag) that may cause many seeks. Chrome usually finishes each
   * seek before the next drag step, so `seekInProgress` alone can't merge them: every seek
   * between begin and end counts as one event. Flagging of frames is unaffected.
   */
  beginSeekGesture(): void {
    this.gestureActive = true;
    this.gestureCounted = false;
  }

  endSeekGesture(): void {
    this.gestureActive = false;
  }

  onSeeking(): void {
    // Overlapping seeks (a new one aborts the one in progress) are one event, and so are
    // all seeks within one gesture.
    const merged = this.seekInProgress || (this.gestureActive && this.gestureCounted);
    if (!merged) this.count++;
    if (this.gestureActive) this.gestureCounted = true;
    this.seekInProgress = true;
    this.pending = true;
  }

  onSeeked(): void {
    this.seekInProgress = false;
    this.pending = true;
  }

  /** Call once per presented frame, in order. */
  check(mediaTimeSec: number): boolean {
    const deltaSec = mediaTimeSec - this.lastMediaTimeSec;
    const jumped =
      this.lastMediaTimeSec !== Number.NEGATIVE_INFINITY &&
      (deltaSec < 0 || deltaSec > this.maxForwardJumpSec);
    const discontinuity = this.pending || this.seekInProgress || jumped;
    // A jump that no seek explains (loop, stall, backgrounded tab) is its own event.
    if (jumped && !this.pending && !this.seekInProgress) this.count++;
    if (!this.seekInProgress) this.pending = false;
    this.lastMediaTimeSec = mediaTimeSec;
    return discontinuity;
  }
}
