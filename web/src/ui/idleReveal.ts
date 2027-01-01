/**
 * When one slide-in panel (the settings drawer or the playback bar) or the cursor is shown (SPEC
 * 6.1). Pure: no DOM, no timers; the caller passes in `nowMs` and asks. A poke shows it; it stays
 * for `hideAfterMs` after the last poke, and while something holds it (the pointer over the panel,
 * a control in it with focus, an open menu).
 */
export class IdleReveal {
  private lastPokeMs = Number.NEGATIVE_INFINITY;
  private holds = 0;

  constructor(private readonly hideAfterMs = 2500) {}

  /** The mouse moved or a key was pressed. */
  poke(nowMs: number): void {
    this.lastPokeMs = nowMs;
  }

  /** Something wants the drawer kept open; call `release` when it is done. Holds nest. */
  hold(): void {
    this.holds++;
  }

  release(nowMs: number): void {
    this.holds = Math.max(0, this.holds - 1);
    this.lastPokeMs = nowMs; // the full delay starts when the hold ends
  }

  /** Shown now? */
  visible(nowMs: number): boolean {
    return this.holds > 0 || nowMs - this.lastPokeMs < this.hideAfterMs;
  }
}
