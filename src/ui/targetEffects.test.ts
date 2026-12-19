import { describe, expect, it, vi } from 'vitest';
import type { TargetPair } from '../game/targets';
import { TargetEffects, glideMs, ringFadeMs } from './targetEffects';

const pair: TargetPair = {
  left: { xPx: 400, yPx: 300, radiusPx: 50 },
  right: { xPx: 800, yPx: 300, radiusPx: 50 },
};

function setup() {
  const redraw = vi.fn();
  const waiting: (() => void)[] = [];
  const effects = new TargetEffects(redraw, (callback) => waiting.push(callback));
  return { effects, redraw, waiting };
}

describe('TargetEffects', () => {
  it('draws the targets where they are, with full outlines, when nothing is going on', () => {
    const { effects, waiting } = setup();
    expect(effects.placed(pair, 5000)).toBe(pair);
    expect(effects.ringAlpha(5000)).toBe(1);
    expect(waiting).toHaveLength(0);
  });

  it('glides from where they were, fast at first', () => {
    const { effects } = setup();
    effects.startGlide({ dxPx: 40, dyPx: -20 }, 1000);
    expect(effects.placed(pair, 1000).left).toEqual({ xPx: 360, yPx: 320, radiusPx: 50 });
    expect(effects.placed(pair, 1000 + glideMs / 2).right.xPx).toBe(800 - 40 / 8);
    expect(effects.placed(pair, 1000 + glideMs)).toBe(pair);
  });

  it('stops a glide at once', () => {
    const { effects } = setup();
    effects.startGlide({ dxPx: 40, dyPx: 0 }, 1000);
    effects.stopGlide();
    expect(effects.placed(pair, 1001)).toBe(pair);
  });

  it('fades the outlines, turning back from where a fade had got to', () => {
    const { effects, redraw } = setup();
    effects.fadeRingsTo(0, 1000);
    expect(redraw).toHaveBeenCalledOnce();
    expect(effects.ringAlpha(1000 + ringFadeMs / 4)).toBe(0.75);
    effects.fadeRingsTo(0, 1000 + ringFadeMs / 4); // already on its way there
    expect(redraw).toHaveBeenCalledOnce();
    const turnMs = 1000 + ringFadeMs / 2;
    effects.fadeRingsTo(1, turnMs);
    expect(effects.ringAlpha(turnMs)).toBe(0.5);
    expect(effects.ringAlpha(turnMs + ringFadeMs)).toBe(1);
  });

  it('asks for one redraw at a time, until the effects are done', () => {
    const { effects, redraw, waiting } = setup();
    effects.startGlide({ dxPx: 40, dyPx: 0 }, 1000);
    effects.fadeRingsTo(0, 1000);
    redraw.mockClear();
    effects.placed(pair, 1100);
    effects.ringAlpha(1100);
    effects.ringAlpha(1100);
    expect(waiting).toHaveLength(1);
    waiting.shift()?.();
    expect(redraw).toHaveBeenCalledOnce();
    effects.ringAlpha(1200);
    expect(waiting).toHaveLength(1);
    waiting.shift()?.();
    effects.placed(pair, 1000 + ringFadeMs);
    effects.ringAlpha(1000 + ringFadeMs);
    expect(waiting).toHaveLength(0);
  });
});
