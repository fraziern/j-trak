import { mirrorTransform } from './mirror';

export interface OverlayView {
  widthPx: number;
  heightPx: number;
  /** The context already mirrors; overlays only need this to keep text readable. */
  mirrored: boolean;
}

/** Draws on top of the video in *unmirrored* video pixel coordinates. */
export type Overlay = (ctx: CanvasRenderingContext2D, view: OverlayView) => void;

/**
 * Draws a <video> onto a canvas at the video's native resolution; CSS scales it to fit.
 * The frame scheduler calls draw() per presented frame; seeks while paused also redraw here
 * so scrubbing always shows the current frame. Mirroring is applied here, at display time only.
 */
export class VideoCanvas {
  private readonly ctx: CanvasRenderingContext2D;
  private video: HTMLVideoElement | null = null;
  private readonly overlays: Overlay[] = [];
  private mirroredValue = false;

  constructor(readonly canvas: HTMLCanvasElement) {
    const ctx = canvas.getContext('2d', { alpha: false });
    if (ctx === null) throw new Error('Canvas 2D context unavailable');
    this.ctx = ctx;
  }

  get mirrored(): boolean {
    return this.mirroredValue;
  }

  set mirrored(value: boolean) {
    this.mirroredValue = value;
    this.draw(); // show the change even while paused
  }

  addOverlay(overlay: Overlay): void {
    this.overlays.push(overlay);
  }

  attach(video: HTMLVideoElement): void {
    this.detach();
    this.video = video;
    video.addEventListener('seeked', this.draw);
    this.draw();
  }

  detach(): void {
    this.video?.removeEventListener('seeked', this.draw);
    this.video = null;
  }

  readonly draw = (): void => {
    const video = this.video;
    if (video === null) return;
    const { canvas, ctx } = this;
    // A camera can change resolution mid-stream; resizing also resets the context state.
    if (canvas.width !== video.videoWidth || canvas.height !== video.videoHeight) {
      canvas.width = video.videoWidth;
      canvas.height = video.videoHeight;
    }
    const view: OverlayView = {
      widthPx: canvas.width,
      heightPx: canvas.height,
      mirrored: this.mirroredValue,
    };
    ctx.setTransform(...mirrorTransform(view.widthPx, view.mirrored));
    ctx.drawImage(video, 0, 0, view.widthPx, view.heightPx);
    for (const overlay of this.overlays) {
      ctx.save();
      overlay(ctx, view);
      ctx.restore();
    }
    ctx.setTransform(1, 0, 0, 1, 0, 0);
  };
}
