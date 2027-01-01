// @vitest-environment happy-dom
import { afterEach, describe, expect, it, vi } from 'vitest';
import { PlaybackControls, type PlaybackControlsElements } from './playbackControls';

let controls: PlaybackControls | null = null;

afterEach(() => {
  controls?.destroy();
  controls = null;
  document.body.innerHTML = '';
});

function setup(durationSec = 10): {
  el: PlaybackControlsElements;
  video: HTMLVideoElement;
  playSpy: ReturnType<typeof vi.fn>;
} {
  const el: PlaybackControlsElements = {
    playButton: document.createElement('button'),
    seekSlider: document.createElement('input'),
    timeLabel: document.createElement('span'),
    rateSelect: document.createElement('select'),
  };
  el.seekSlider.type = 'range';
  el.seekSlider.step = 'any';
  document.body.append(el.playButton, el.seekSlider, el.timeLabel, el.rateSelect);

  const video = document.createElement('video');
  Object.defineProperty(video, 'duration', {
    value: durationSec,
    configurable: true,
    writable: true,
  });
  const playSpy = vi.fn(() => Promise.resolve());
  video.play = playSpy;

  controls = new PlaybackControls(el);
  return { el, video, playSpy };
}

function pointer(type: string, pointerId = 1): PointerEvent {
  return new PointerEvent(type, { bubbles: true, pointerId });
}

/** Attaches a listener that records every scrub start (true) / end (false). */
function recordScrub(): boolean[] {
  const changes: boolean[] = [];
  if (controls) {
    controls.onScrubChange = (scrubbing) => {
      changes.push(scrubbing);
    };
  }
  return changes;
}

describe('PlaybackControls', () => {
  it('starts disabled and enables on attach with the clip duration', () => {
    const { el, video } = setup(10);
    expect(el.playButton.disabled).toBe(true);
    controls?.attach(video);
    expect(el.playButton.disabled).toBe(false);
    expect(el.seekSlider.max).toBe('10');
  });

  it('reports one scrub start and end per slider drag', () => {
    const { el, video } = setup();
    controls?.attach(video);
    const changes = recordScrub();
    el.seekSlider.dispatchEvent(pointer('pointerdown'));
    document.dispatchEvent(pointer('pointerup'));
    document.dispatchEvent(pointer('pointerup'));
    expect(changes).toEqual([true, false]);
  });

  it('only the pointer that started the drag ends it (multi-touch)', () => {
    const { el, video } = setup();
    controls?.attach(video);
    const changes = recordScrub();
    el.seekSlider.dispatchEvent(pointer('pointerdown', 1));
    el.seekSlider.dispatchEvent(pointer('pointerdown', 2));
    document.dispatchEvent(pointer('pointerup', 2));
    el.seekSlider.dispatchEvent(pointer('lostpointercapture', 2)); // Chrome, touch
    expect(changes).toEqual([true]);
    controls?.updateTime(5);
    expect(el.seekSlider.value).toBe('0'); // still scrubbing: thumb stays under finger 1
    document.dispatchEvent(pointer('pointercancel', 1));
    expect(changes).toEqual([true, false]);
  });

  it('a blur with no drag active reports nothing', () => {
    const { video } = setup();
    controls?.attach(video);
    const changes = recordScrub();
    window.dispatchEvent(new Event('blur'));
    expect(changes).toEqual([]);
  });

  it('a lost release (window blur, lost capture) or detach ends the drag', () => {
    const { el, video } = setup();
    controls?.attach(video);
    const changes = recordScrub();
    el.seekSlider.dispatchEvent(pointer('pointerdown'));
    window.dispatchEvent(new Event('blur'));
    el.seekSlider.dispatchEvent(pointer('pointerdown'));
    el.seekSlider.dispatchEvent(pointer('lostpointercapture'));
    el.seekSlider.dispatchEvent(pointer('pointerdown'));
    controls?.detach();
    expect(changes).toEqual([true, false, true, false, true, false]);
  });

  it('a click on the slider without movement does not freeze it', () => {
    const { el, video } = setup();
    controls?.attach(video);
    el.seekSlider.dispatchEvent(pointer('pointerdown'));
    controls?.updateTime(3);
    expect(el.seekSlider.value).toBe('0'); // scrubbing: frame updates must not move the thumb
    document.dispatchEvent(pointer('pointerup'));
    controls?.updateTime(4);
    expect(el.seekSlider.value).toBe('4');
  });

  it('detach disables the controls and clears the old clip', () => {
    const { el, video } = setup(10);
    controls?.attach(video);
    controls?.updateTime(5);
    controls?.detach();
    expect(el.playButton.disabled).toBe(true);
    expect(el.seekSlider.max).toBe('0');
    expect(el.seekSlider.value).toBe('0');
    expect(el.timeLabel.textContent).toBe('0:00.000 / 0:00.000');
  });

  it('Space toggles playback once and prevents page scroll', () => {
    const { video, playSpy } = setup();
    controls?.attach(video);
    const e = new KeyboardEvent('keydown', { code: 'Space', bubbles: true, cancelable: true });
    document.body.dispatchEvent(e);
    expect(playSpy).toHaveBeenCalledTimes(1);
    expect(e.defaultPrevented).toBe(true);
  });

  it('Space is left alone on focused buttons and selects, but works on the slider', () => {
    const { el, video, playSpy } = setup();
    controls?.attach(video);
    const space = (): KeyboardEvent =>
      new KeyboardEvent('keydown', { code: 'Space', bubbles: true });
    el.playButton.dispatchEvent(space());
    el.rateSelect.dispatchEvent(space());
    expect(playSpy).not.toHaveBeenCalled();
    el.seekSlider.dispatchEvent(space());
    expect(playSpy).toHaveBeenCalledTimes(1);
  });

  it('holding Space (key repeat) does not toggle again', () => {
    const { video, playSpy } = setup();
    controls?.attach(video);
    const e = new KeyboardEvent('keydown', {
      code: 'Space',
      bubbles: true,
      cancelable: true,
      repeat: true,
    });
    document.body.dispatchEvent(e);
    expect(playSpy).not.toHaveBeenCalled();
    expect(e.defaultPrevented).toBe(true); // still no page scroll while held
  });

  it('handles an infinite duration until the real one is known', () => {
    const { el, video } = setup(Number.POSITIVE_INFINITY);
    controls?.attach(video);
    expect(el.seekSlider.max).toBe('0');
    Object.defineProperty(video, 'duration', { value: 7.5 });
    video.dispatchEvent(new Event('durationchange'));
    expect(el.seekSlider.max).toBe('7.5');
  });
});
