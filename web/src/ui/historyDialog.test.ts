// @vitest-environment happy-dom
import { IDBFactory } from 'fake-indexeddb';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { sampleDetail, sampleRecord } from '../game/testRounds';
import { byId } from './dom';
import { HistoryDialog } from './historyDialog';
import { RoundHistory } from './roundHistory';
import { RoundStore } from './roundStore';

beforeEach(() => {
  const buttons = ['button', 'close', 'clear', 'export', 'import']
    .map((id) => `<button id="history-${id}"></button>`)
    .join('');
  document.body.innerHTML = `${buttons}<input id="history-import-input" type="file" />
    <div id="history-dialog" hidden tabindex="-1"><div id="history-body"></div><p id="history-storage"></p></div>`;
});

async function setup() {
  const notify = vi.fn();
  const openRound = vi.fn();
  const factory = new IDBFactory();
  const history = new RoundHistory({ notify, openStore: () => RoundStore.open(factory) });
  await history.importRounds([{ record: sampleRecord(1000), detail: sampleDetail() }]);
  const dialog = new HistoryDialog({ history, openRound, notify });
  byId('history-button', HTMLButtonElement).click();
  await vi.waitFor(() => {
    expect(dialog.isOpen).toBe(true);
  });
  return { dialog, history, openRound };
}

describe('HistoryDialog', () => {
  it('opens on the saved rounds with the keyboard in it, and gives it back when closed', async () => {
    const { dialog, openRound } = await setup();
    expect(document.activeElement?.id).toBe('history-close');
    const open = [...document.querySelectorAll('#history-body button')].find(
      (b) => b.textContent === 'Open',
    );
    (open as HTMLButtonElement | undefined)?.click();
    expect(openRound).toHaveBeenCalledWith(expect.objectContaining({ endedAtMs: 1000 }));
    byId('history-dialog', HTMLElement).dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Escape' }),
    );
    expect(dialog.isOpen).toBe(false);
    expect(document.activeElement?.id).toBe('history-button');
  });

  it('can be hidden without taking the keyboard', async () => {
    const { dialog } = await setup();
    dialog.hide();
    expect(dialog.isOpen).toBe(false);
    expect(document.activeElement?.id).not.toBe('history-button');
  });

  it('clears the history only when the player agrees', async () => {
    const { history } = await setup();
    const confirm = vi.fn(() => false);
    vi.stubGlobal('confirm', confirm);
    byId('history-clear', HTMLButtonElement).click();
    expect(history.records).toHaveLength(1);
    confirm.mockReturnValue(true);
    byId('history-clear', HTMLButtonElement).click();
    expect(history.records).toEqual([]);
    vi.unstubAllGlobals();
  });
});
