/** The big round timer on the stage (SPEC 5.4). */
import { formatClock } from '../game/drill';

/** The timer grows through this many last seconds: 1x at their start, 2x at zero. */
const lowSec = 10;

export class RoundTimer {
  constructor(private readonly el: HTMLElement) {}

  /** A timed round's seconds left. */
  showLeft(secondsLeft: number): void {
    this.show(secondsLeft);
    this.el.classList.toggle('low', secondsLeft <= lowSec);
    const scale = 1 + (lowSec - Math.min(lowSec, secondsLeft)) / 10;
    this.el.style.setProperty('--timer-scale', String(scale));
  }

  /** An untimed run's seconds so far, in the same style without the growth. */
  showElapsed(seconds: number): void {
    this.show(Math.floor(seconds));
  }

  hide(): void {
    this.el.hidden = true;
    this.el.classList.remove('low');
    this.el.style.removeProperty('--timer-scale');
  }

  private show(seconds: number): void {
    this.el.textContent = formatClock(seconds);
    this.el.hidden = false;
  }
}
