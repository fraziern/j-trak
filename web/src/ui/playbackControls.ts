import { formatTimeSec } from './format';

export const playbackRates = [0.1, 0.25, 0.5, 1, 1.5, 2] as const;

export interface PlaybackControlsElements {
  playButton: HTMLButtonElement;
  seekSlider: HTMLInputElement;
  timeLabel: HTMLElement;
  rateSelect: HTMLSelectElement;
}

/** Elements that handle Space themselves (activation, typing, opening a list). Range sliders don't. */
function handlesSpaceItself(target: EventTarget | null): boolean {
  return (
    (target instanceof HTMLInputElement && target.type !== 'range') ||
    target instanceof HTMLButtonElement ||
    target instanceof HTMLSelectElement ||
    target instanceof HTMLTextAreaElement
  );
}

/** Play/pause, seek and playback-rate controls bound to one <video> at a time. */
export class PlaybackControls {
  private video: HTMLVideoElement | null = null;
  private isScrubbing = false;
  /** The pointer whose drag is scrubbing; only its release ends the drag. */
  private scrubPointerId: number | null = null;
  private readonly listeners = new AbortController();
  /** Called when a slider drag starts (true) and ends (false); one drag = one seek gesture. */
  onScrubChange: ((scrubbing: boolean) => void) | null = null;

  constructor(private readonly el: PlaybackControlsElements) {
    for (const rate of playbackRates) {
      const option = document.createElement('option');
      option.value = String(rate);
      option.textContent = `${String(rate)}×`;
      option.selected = rate === 1;
      el.rateSelect.append(option);
    }

    const opts = { signal: this.listeners.signal };
    el.playButton.addEventListener(
      'click',
      () => {
        this.togglePlay();
      },
      opts,
    );
    el.seekSlider.addEventListener(
      'pointerdown',
      (e) => {
        if (this.scrubPointerId !== null) return; // a second finger joins the same drag
        this.scrubPointerId = e.pointerId;
        this.setScrubbing(true);
      },
      opts,
    );
    el.seekSlider.addEventListener(
      'input',
      () => {
        if (this.video !== null) this.video.currentTime = Number(el.seekSlider.value);
      },
      opts,
    );
    // A click without movement fires no `change`, so end scrubbing on the release of the
    // pointer that started it, anywhere on the page.
    for (const type of ['pointerup', 'pointercancel'] as const) {
      document.addEventListener(
        type,
        (e) => {
          if (e.pointerId === this.scrubPointerId) this.setScrubbing(false);
        },
        opts,
      );
    }
    // The release can be lost (alt-tab or an OS dialog mid-drag); don't stay scrubbing forever.
    el.seekSlider.addEventListener(
      'lostpointercapture',
      (e) => {
        // Touch/pen get implicit capture per finger: only the dragging pointer's loss counts.
        if (e.pointerId === this.scrubPointerId) this.setScrubbing(false);
      },
      opts,
    );
    window.addEventListener(
      'blur',
      () => {
        this.setScrubbing(false);
      },
      opts,
    );
    el.rateSelect.addEventListener(
      'change',
      () => {
        if (this.video !== null) this.video.playbackRate = Number(el.rateSelect.value);
      },
      opts,
    );
    document.addEventListener(
      'keydown',
      (e) => {
        if (e.code === 'Space' && !handlesSpaceItself(e.target)) {
          e.preventDefault();
          if (e.repeat) return; // holding Space must not toggle repeatedly
          this.togglePlay();
        }
      },
      opts,
    );
    this.reset();
  }

  attach(video: HTMLVideoElement): void {
    this.detach();
    this.video = video;
    video.playbackRate = Number(this.el.rateSelect.value);
    for (const type of ['play', 'pause', 'ended'] as const) {
      video.addEventListener(type, this.updatePlayButton);
    }
    video.addEventListener('durationchange', this.updateDuration);
    this.updateDuration();
    this.setEnabled(true);
    this.updatePlayButton();
    this.updateTime(video.currentTime);
  }

  /** Unbinds the current video and returns the controls to their disabled, empty state. */
  detach(): void {
    const video = this.video;
    if (video !== null) {
      for (const type of ['play', 'pause', 'ended'] as const) {
        video.removeEventListener(type, this.updatePlayButton);
      }
      video.removeEventListener('durationchange', this.updateDuration);
    }
    this.video = null;
    this.reset();
  }

  /** Removes all listeners, including the document-level ones. */
  destroy(): void {
    this.detach();
    this.listeners.abort();
  }

  /** Call on every drawn frame so the slider and time label track the presented frame. */
  updateTime(mediaTimeSec: number): void {
    if (this.video === null) return;
    if (!this.isScrubbing) this.el.seekSlider.value = String(mediaTimeSec);
    this.el.timeLabel.textContent = `${formatTimeSec(mediaTimeSec)} / ${formatTimeSec(this.video.duration)}`;
  }

  private togglePlay(): void {
    const video = this.video;
    if (video === null) return;
    if (video.paused || video.ended) {
      video.play().catch((err: unknown) => {
        console.error('Playback failed', err);
      });
    } else {
      video.pause();
    }
  }

  /** Duration can be Infinity/NaN (e.g. MediaRecorder .webm) until the browser learns it. */
  private readonly updateDuration = (): void => {
    const durationSec = this.video?.duration ?? 0;
    this.el.seekSlider.max = String(Number.isFinite(durationSec) ? durationSec : 0);
  };

  private readonly updatePlayButton = (): void => {
    const playing = this.video !== null && !this.video.paused && !this.video.ended;
    this.el.playButton.textContent = playing ? 'Pause' : 'Play';
  };

  private setScrubbing(scrubbing: boolean): void {
    if (!scrubbing) this.scrubPointerId = null;
    if (this.isScrubbing === scrubbing) return;
    this.isScrubbing = scrubbing;
    this.onScrubChange?.(scrubbing);
  }

  private reset(): void {
    this.setScrubbing(false);
    this.el.seekSlider.max = '0';
    this.el.seekSlider.value = '0';
    this.el.timeLabel.textContent = `${formatTimeSec(0)} / ${formatTimeSec(0)}`;
    this.el.playButton.textContent = 'Play';
    this.setEnabled(false);
  }

  private setEnabled(enabled: boolean): void {
    this.el.playButton.disabled = !enabled;
    this.el.seekSlider.disabled = !enabled;
    this.el.rateSelect.disabled = !enabled;
  }
}
