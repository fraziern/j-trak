import type { ArcadeKind, ArcadePopup } from '../game/arcade';

/** How long a popup rises and fades; the same number is in style.css (`--arcade-sec`). */
export const popupLifeMs = 1800;
/** A popup starts at least this long after the one before it, so two never write over each other. */
export const popupGapMs = 650;
/** The most popups waiting; a longer line drops the oldest waiting one. */
const maxQueued = 6;

/**
 * Arcade-style popups (SPEC 5.11): big colorful messages that appear at the bottom of the stage
 * and rise while fading. DOM and CSS only (display, not physics, so the wall clock is fine).
 * Popups that fire together wait in line and start `popupGapMs` apart; each plays its sound
 * through `onShow` as it appears.
 */
export class ArcadePopups {
  enabled = true;
  private queue: ArcadePopup[] = [];
  private lastStartMs = Number.NEGATIVE_INFINITY;
  private timer: ReturnType<typeof setTimeout> | null = null;

  constructor(
    private readonly root: HTMLElement,
    private readonly onShow: (popup: ArcadePopup) => void = () => undefined,
  ) {}

  show(popup: ArcadePopup): void {
    if (!this.enabled) return;
    this.queue.push(popup);
    if (this.queue.length > maxQueued) this.queue.shift();
    this.pump();
  }

  clear(): void {
    this.queue = [];
    if (this.timer !== null) clearTimeout(this.timer);
    this.timer = null;
    this.root.replaceChildren();
  }

  private pump(): void {
    if (this.timer !== null) return;
    const next = this.queue[0];
    if (next === undefined) return;
    const waitMs = this.lastStartMs + popupGapMs - performance.now();
    if (waitMs > 0) {
      this.timer = setTimeout(() => {
        this.timer = null;
        this.pump();
      }, waitMs);
      return;
    }
    this.queue.shift();
    this.start(next);
    this.pump();
  }

  private start(popup: ArcadePopup): void {
    this.lastStartMs = performance.now();
    const node = document.createElement('div');
    node.className = `arcade-popup arcade-${popup.kind satisfies ArcadeKind}`;
    node.textContent = popup.text;
    node.style.setProperty('--arcade-dx', `${String(Math.round((Math.random() - 0.5) * 80))}px`);
    node.style.setProperty('--arcade-tilt', `${String(Math.round((Math.random() - 0.5) * 10))}deg`);
    this.root.append(node);
    setTimeout(() => {
      node.remove();
    }, popupLifeMs + 100);
    this.onShow(popup);
  }
}
