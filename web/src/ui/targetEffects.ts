/**
 * How the targets are drawn while something about them changes, for display only: the circles glide
 * to where an auto-correction moved them (SPEC 5.9), and their outlines fade out while a timed round
 * runs. Times are wall-clock ms passed in. A paused frame has no loop to redraw it, so while an
 * effect runs this asks for redraws itself.
 */
import { translatePair, type Shift } from '../game/autoCorrect';
import type { TargetPair } from '../game/targets';

export const glideMs = 500;
export const ringFadeMs = 800;

export class TargetEffects {
  private glide: { shift: Shift; startMs: number } | null = null;
  private fade = { from: 1, to: 1, startMs: 0 };
  /** One redraw at a time: the effects are read several times per draw. */
  private redrawPending = false;

  constructor(
    private readonly redraw: () => void,
    // Wrapped: the browser's own function may not be called as a method of this object.
    private readonly nextFrame: (callback: () => void) => void = (callback) => {
      requestAnimationFrame(callback);
    },
  ) {}

  /** The targets were just moved by `shift`: draws them on their way there. */
  startGlide(shift: Shift, nowMs: number): void {
    this.glide = { shift, startMs: nowMs };
  }

  /** Draws the targets where they are from now on. */
  stopGlide(): void {
    this.glide = null;
  }

  /** Where to draw the targets now. */
  placed(pair: TargetPair, nowMs: number): TargetPair {
    if (this.glide === null) return pair;
    const { shift, startMs } = this.glide;
    const k = (nowMs - startMs) / glideMs;
    if (k >= 1) {
      this.glide = null;
      return pair;
    }
    this.redrawSoon();
    const remaining = (1 - k) ** 3; // the share of the way still to go: fast at first, easing in
    return translatePair(pair, { dxPx: -remaining * shift.dxPx, dyPx: -remaining * shift.dyPx });
  }

  /** Fades the outlines to this opacity (the fill and center dots stay). */
  fadeRingsTo(alpha: number, nowMs: number): void {
    if (alpha === this.fade.to) return;
    this.fade = { from: this.ringAlpha(nowMs), to: alpha, startMs: nowMs };
    this.redraw();
  }

  /** The opacity of the outlines now. */
  ringAlpha(nowMs: number): number {
    const { from, to, startMs } = this.fade;
    const k = Math.min(1, (nowMs - startMs) / ringFadeMs);
    if (k < 1) this.redrawSoon();
    return from + (to - from) * k;
  }

  private redrawSoon(): void {
    if (this.redrawPending) return;
    this.redrawPending = true;
    this.nextFrame(() => {
      this.redrawPending = false;
      this.redraw();
    });
  }
}
