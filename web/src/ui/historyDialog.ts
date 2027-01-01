/**
 * The Round history card (SPEC 5.6, 8.3): opens from its button in the drawer, shows the saved
 * rounds (`historyView.ts`), and deletes, edits, clears, exports and imports them.
 */
import type { RoundRecord } from '../game/history';
import { parseExport, serializeExport } from '../game/roundDetail';
import { byId } from './dom';
import { downloadTextFile } from './downloadFile';
import { renderHistory } from './historyView';
import type { RoundHistory } from './roundHistory';
import { storageStatus } from './roundStore';

export interface HistoryDialogOptions {
  history: RoundHistory;
  /** Opens a saved round's dashboard. */
  openRound: (record: RoundRecord) => void;
  /** Shows the player a short message. */
  notify: (message: string) => void;
}

export class HistoryDialog {
  private readonly dialog = byId('history-dialog', HTMLElement);
  private readonly body = byId('history-body', HTMLElement);
  private readonly storageLine = byId('history-storage', HTMLElement);
  private readonly openButton = byId('history-button', HTMLButtonElement);
  private readonly closeButton = byId('history-close', HTMLButtonElement);
  private readonly importInput = byId('history-import-input', HTMLInputElement);
  private readonly history: RoundHistory;
  private readonly openRound: HistoryDialogOptions['openRound'];
  private readonly notify: HistoryDialogOptions['notify'];

  constructor({ history, openRound, notify }: HistoryDialogOptions) {
    this.history = history;
    this.openRound = openRound;
    this.notify = notify;
    this.openButton.addEventListener('click', () => {
      void this.open();
    });
    this.closeButton.addEventListener('click', () => {
      this.close();
    });
    this.dialog.addEventListener('keydown', (e) => {
      if (e.key === 'Escape') this.close();
    });
    byId('history-clear', HTMLButtonElement).addEventListener('click', () => {
      this.clear();
    });
    byId('history-export', HTMLButtonElement).addEventListener('click', () => {
      void this.exportFile();
    });
    byId('history-import', HTMLButtonElement).addEventListener('click', () => {
      this.importInput.click();
    });
    this.importInput.addEventListener('change', () => {
      const file = this.importInput.files?.[0];
      this.importInput.value = ''; // so the same file can be chosen again
      if (file !== undefined) void this.importFile(file);
    });
  }

  get isOpen(): boolean {
    return !this.dialog.hidden;
  }

  /** Puts the keyboard in the card. */
  focus(): void {
    this.closeButton.focus();
  }

  hide(): void {
    this.dialog.hidden = true;
  }

  /** Dev only (`?demohistory`): shows these rounds, with nothing to open, edit or delete. */
  showDemo(records: readonly RoundRecord[]): void {
    this.dialog.hidden = false;
    renderHistory(this.body, records);
  }

  private async open(): Promise<void> {
    await this.history.ready;
    this.render();
    this.dialog.hidden = false;
    this.focus();
  }

  private close(): void {
    this.hide();
    this.openButton.focus();
  }

  /** Fills the card: the rounds, and a line on whether the browser keeps them. */
  private render(): void {
    const { history } = this;
    renderHistory(this.body, history.records, {
      hasDetail: (r) => history.hasDetail(r),
      open: this.openRound,
      remove: (r) => {
        if (window.confirm(removeQuestion(r))) history.remove(r);
        return history.records;
      },
      edit: (r, change) => {
        history.edit(r, change);
        return history.records;
      },
    });
    void storageStatus().then((text) => {
      this.storageLine.textContent = text;
    });
  }

  private clear(): void {
    if (
      this.history.records.length === 0 ||
      !window.confirm('Delete all saved rounds, with their saved dashboards?')
    )
      return;
    this.history.clear();
    this.render(); // nothing left: the card says so, and still offers Import
  }

  private async exportFile(): Promise<void> {
    try {
      const rounds = await this.history.exportRounds();
      if (rounds.length === 0) {
        this.notify('No rounds to export yet');
        return;
      }
      const day = new Date().toISOString().slice(0, 10);
      downloadTextFile(`j-trak-history-${day}.json`, serializeExport(rounds), 'application/json');
    } catch {
      this.notify('The history could not be exported');
    }
  }

  private async importFile(file: File): Promise<void> {
    try {
      const rounds = parseExport(await file.text());
      if (rounds.length === 0) {
        this.notify('That file has no rounds J-Trak can read');
        return;
      }
      const { added, known } = await this.history.importRounds(rounds);
      this.render();
      this.notify(
        `Imported ${String(added)} round${added === 1 ? '' : 's'}${known > 0 ? `, ${String(known)} already here` : ''}`,
      );
    } catch {
      this.notify('The rounds could not be imported');
    }
  }
}

function removeQuestion(record: RoundRecord): string {
  const when = new Date(record.endedAtMs).toLocaleString(undefined, {
    dateStyle: 'medium',
    timeStyle: 'short',
  });
  return record.throws === 0
    ? `The round of ${when} has no throws (probably started by mistake). Delete it?`
    : `Delete the round of ${when}, with its saved dashboard?`;
}
