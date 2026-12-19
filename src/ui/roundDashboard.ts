/**
 * The full-screen card a round ends with (SPEC 5.8), which also shows a past round again from Round
 * history (SPEC 8.3). What is drawn in it is `dashboard/dashboardView.ts`.
 */
import type { RoundRecord } from '../game/history';
import type { RoundDetail } from '../game/roundDetail';
import { Dashboard, type DashboardData } from './dashboard/dashboardView';
import { byId } from './dom';

export interface RoundDashboardOptions {
  /** Again: play another round. */
  onAgain: () => void;
  /** The round just played was closed. */
  onClose: () => void;
  /** A past round was closed: back to Round history. */
  onClosePast: () => void;
}

export class RoundDashboard {
  private readonly card = byId('drill-summary', HTMLElement);
  private readonly title = byId('dashboard-title', HTMLElement);
  private readonly againButton = byId('drill-again', HTMLButtonElement);
  private readonly closeButton = byId('drill-close', HTMLButtonElement);
  private readonly view = new Dashboard(byId('dashboard-body', HTMLElement));
  /** A saved round is shown (from Round history), not the one that just ended. */
  private viewingPast = false;
  private readonly options: RoundDashboardOptions;

  constructor(options: RoundDashboardOptions) {
    this.options = options;
    this.againButton.addEventListener('click', options.onAgain);
    this.closeButton.addEventListener('click', () => {
      this.close();
    });
    // The card is modal. On the window, in the capture phase: a click on a chart leaves the focus on
    // the page, and nothing behind (the drawer, the playback keys) may get Escape, Tab or Space.
    window.addEventListener(
      'keydown',
      (e) => {
        this.onKey(e);
      },
      true,
    );
  }

  get isOpen(): boolean {
    return !this.card.hidden;
  }

  /** Shows the round that just ended, also in place of a past round that is open. */
  show(data: DashboardData): void {
    this.resetHeader();
    this.draw(data);
  }

  /** Puts the keyboard in the card. */
  focus(): void {
    this.againButton.focus();
  }

  /** Shows a saved round; `earlier` are the rounds before it. False if it cannot be drawn. */
  showPast(record: RoundRecord, detail: RoundDetail, earlier: readonly RoundRecord[]): boolean {
    const { durationSec, plannedSec } = record;
    try {
      this.draw({ ...detail, durationSec, plannedSec, history: earlier });
    } catch {
      this.hide(); // leaves nothing half open
      return false;
    }
    this.viewingPast = true;
    const when = new Date(record.endedAtMs).toLocaleString(undefined, {
      dateStyle: 'medium',
      timeStyle: 'short',
    });
    const pattern = record.pattern === undefined ? '' : ` · ${record.pattern}`;
    this.title.textContent = `Round of ${when}${pattern}`;
    this.againButton.hidden = true;
    this.closeButton.focus();
    return true;
  }

  hide(): void {
    this.card.hidden = true;
    this.view.clear();
    this.resetHeader();
  }

  private draw(data: DashboardData): void {
    this.card.hidden = false; // first: the charts are drawn at their size on screen
    this.view.show(data);
  }

  /** The title and buttons of a round that just ended. */
  private resetHeader(): void {
    this.viewingPast = false;
    this.title.textContent = 'Round complete';
    this.againButton.hidden = false;
  }

  private close(): void {
    if (!this.viewingPast) {
      this.options.onClose();
      return;
    }
    this.hide(); // a round being played, if any, is not touched
    this.options.onClosePast();
  }

  private onKey(e: KeyboardEvent): void {
    if (!this.isOpen) return;
    if (e.key === 'Escape') {
      this.close();
    } else if (e.key === 'Tab') {
      const onAgain = document.activeElement === this.againButton || this.againButton.hidden;
      (onAgain ? this.closeButton : this.againButton).focus();
    } else if (e.code !== 'Space' || e.target instanceof HTMLButtonElement) {
      return;
    }
    e.preventDefault();
    e.stopPropagation();
  }
}
