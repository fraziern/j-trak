// @vitest-environment happy-dom
import { beforeAll, describe, expect, it, vi } from 'vitest';
import { editRound, type RoundEdit, type RoundRecord } from '../game/history';
import { renderHistory, type PastRounds } from './historyView';

// happy-dom has no `new Option()`, which every browser does.
beforeAll(() => {
  vi.stubGlobal('Option', function (text: string, value = text): HTMLOptionElement {
    const option = document.createElement('option');
    option.textContent = text;
    option.value = value;
    return option;
  });
});

const round = (endedAtMs: number, plannedSec: number): RoundRecord => ({
  endedAtMs,
  durationSec: plannedSec,
  plannedSec,
  points: 10,
  hits: 1,
  throws: 2,
  bestStreak: 1,
  balls: 3,
});

function setup(records: RoundRecord[]) {
  let history: readonly RoundRecord[] = records;
  const edits: RoundEdit[] = [];
  const past: PastRounds = {
    hasDetail: () => false,
    open: () => undefined,
    remove: (r) => (history = history.filter((h) => h.endedAtMs !== r.endedAtMs)),
    edit: (r, change) => {
      edits.push(change);
      return (history = history.map((h) =>
        h.endedAtMs === r.endedAtMs ? editRound(r, change) : h,
      ));
    },
  };
  const root = document.createElement('div');
  renderHistory(root, history, past);
  const button = (text: string): HTMLButtonElement => {
    const found = [...root.querySelectorAll('button')].find((b) => b.textContent === text);
    if (found === undefined) throw new Error(`no ${text} button`);
    return found;
  };
  const rows = (): number => root.querySelectorAll('tbody tr').length;
  return { root, edits, button, rows };
}

const balls = (root: HTMLElement): HTMLSelectElement => {
  const found = root.querySelector('select');
  if (found === null) throw new Error('no balls list');
  return found;
};

const pattern = (root: HTMLElement): HTMLInputElement => {
  const found = root.querySelector<HTMLInputElement>('input[type="text"]');
  if (found === null) throw new Error('no pattern input');
  return found;
};

const key = (target: HTMLElement, name: string): void => {
  target.dispatchEvent(new KeyboardEvent('keydown', { key: name, bubbles: true }));
};

describe('Round history controls', () => {
  it('keeps the filter and "Show all" when a round is deleted', () => {
    const many = Array.from({ length: 33 }, (_, i) => round(i + 1, 60));
    const { button, rows } = setup([...many, round(100, 30)]);
    button('1:00').click();
    button('Show all 33 rounds').click();
    button('Delete').click();
    expect(rows()).toBe(32);
    expect(button('1:00').getAttribute('aria-pressed')).toBe('true');
  });

  it('fills the ball count from a siteswap on Enter', () => {
    const { root, edits, button } = setup([round(1, 60)]);
    button('Edit').click();
    pattern(root).value = '552';
    key(pattern(root), 'Enter');
    expect(edits).toEqual([{ balls: 4, pattern: '552' }]);
  });

  it('keeps a ball count chosen after the siteswap', () => {
    const { root, edits, button } = setup([round(1, 60)]);
    button('Edit').click();
    pattern(root).value = '552';
    pattern(root).dispatchEvent(new Event('change'));
    expect(balls(root).value).toBe('4');
    balls(root).value = '5';
    button('Save').click();
    expect(edits).toEqual([{ balls: 5, pattern: '552' }]);
  });

  it('leaves the round alone on Escape', () => {
    const { root, edits, button } = setup([round(1, 60)]);
    button('Edit').click();
    pattern(root).value = '552';
    key(pattern(root), 'Escape');
    expect(edits).toEqual([]);
    expect(root.querySelector('input[type="text"]')).toBeNull();
  });
});
