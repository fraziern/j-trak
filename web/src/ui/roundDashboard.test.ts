// @vitest-environment happy-dom
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { sampleDetail, sampleRecord } from '../game/testRounds';
import { byId } from './dom';
import { RoundDashboard } from './roundDashboard';

const ended = { ...sampleDetail(), durationSec: 30, plannedSec: 30, history: [] };

function setup() {
  const options = { onAgain: vi.fn(), onClose: vi.fn(), onClosePast: vi.fn() };
  const dashboard = new RoundDashboard(options);
  const title = (): string | null => byId('dashboard-title', HTMLElement).textContent;
  const again = byId('drill-again', HTMLButtonElement);
  const close = byId('drill-close', HTMLButtonElement);
  return { ...options, dashboard, title, again, close };
}

beforeEach(() => {
  document.body.innerHTML = `<div id="drill-summary" hidden><h2 id="dashboard-title">Round complete</h2>
    <button id="drill-again"></button><button id="drill-close"></button><div id="dashboard-body"></div></div>`;
});

describe('RoundDashboard', () => {
  it('shows a past round under its date, and goes back to the history when closed', () => {
    const { dashboard, title, again, close, onClose, onClosePast } = setup();
    expect(dashboard.showPast(sampleRecord(1000), sampleDetail(), [])).toBe(true);
    expect(title()).toMatch(/^Round of /);
    expect(again.hidden).toBe(true);
    close.click();
    expect(dashboard.isOpen).toBe(false);
    expect(title()).toBe('Round complete');
    expect(onClosePast).toHaveBeenCalledOnce();
    expect(onClose).not.toHaveBeenCalled();
  });

  it.each([true, false])(
    'shows a round that ends behind a past one as its own (hidden first: %s)',
    (hidden) => {
      const { dashboard, title, again, close, onClose, onClosePast } = setup();
      dashboard.showPast(sampleRecord(1000), sampleDetail(), []);
      if (hidden) dashboard.hide();
      dashboard.show(ended);
      expect(title()).toBe('Round complete');
      expect(again.hidden).toBe(false);
      close.click();
      expect(onClose).toHaveBeenCalledOnce();
      expect(onClosePast).not.toHaveBeenCalled();
    },
  );
});
