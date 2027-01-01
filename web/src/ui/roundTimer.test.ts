// @vitest-environment happy-dom
import { describe, expect, it } from 'vitest';
import { RoundTimer } from './roundTimer';

describe('RoundTimer', () => {
  it('grows through the last 10 seconds, and starts small again', () => {
    const el = document.createElement('div');
    const timer = new RoundTimer(el);
    const scale = (): string => el.style.getPropertyValue('--timer-scale');
    timer.showLeft(65);
    expect([el.textContent, el.hidden, el.classList.contains('low')]).toEqual([
      '1:05',
      false,
      false,
    ]);
    expect(scale()).toBe('1');
    timer.showLeft(5);
    expect(el.classList.contains('low')).toBe(true);
    expect(scale()).toBe('1.5');
    timer.hide();
    expect([el.hidden, el.classList.contains('low'), scale()]).toEqual([true, false, '']);
  });

  it('counts an untimed run up in whole seconds', () => {
    const el = document.createElement('div');
    new RoundTimer(el).showElapsed(61.9);
    expect(el.textContent).toBe('1:01');
    expect(el.classList.contains('low')).toBe(false);
  });
});
