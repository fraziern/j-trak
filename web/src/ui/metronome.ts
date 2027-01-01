import { beatPulse, clampBpm, periodSec } from '../game/metronome';
import type { AudioFeedback } from './audioFeedback';

/** The scheduler wakes this often and schedules ticks up to `lookAheadSec` ahead of the audio clock. */
const wakeMs = 25;
const lookAheadSec = 0.1;
const tickHz = 1000;
const tickSec = 0.06;
const tailSec = 1.5;

/**
 * The metronome (SPEC 5.10): ticks on the AudioContext clock ("a tale of two clocks": a timer wakes
 * often and schedules the ticks just ahead, so a busy main thread cannot make them uneven). It does
 * not judge throws; it only sounds and pulses. While `onTempo` is set the ticks get a soft
 * reverb-like tail, so the sound tells how well the throw rate matches.
 */
export class Metronome {
  onTempo = false;
  /** The tail can be turned off on its own. */
  tailEnabled = true;
  private timer: ReturnType<typeof setInterval> | null = null;
  private bpm = 120;
  private nextTickSec = 0;
  /** The newest scheduled ticks, on the audio clock. */
  private ticksSec: number[] = [];
  private tailBuffer: AudioBuffer | null = null;

  constructor(private readonly audio: AudioFeedback) {}

  get running(): boolean {
    return this.timer !== null;
  }

  start(bpm: number): void {
    this.stop();
    const ctx = this.audio.context;
    if (ctx === null) return; // no audio yet: the visual pulse also stays off
    this.bpm = clampBpm(bpm);
    this.nextTickSec = ctx.currentTime + 0.1;
    this.ticksSec = [];
    this.timer = setInterval(() => {
      this.schedule();
    }, wakeMs);
    this.schedule();
  }

  stop(): void {
    if (this.timer !== null) clearInterval(this.timer);
    this.timer = null;
    this.onTempo = false;
  }

  /** Takes effect from the next tick. */
  setBpm(bpm: number): void {
    this.bpm = clampBpm(bpm);
  }

  /** 0..1: how strongly to pulse now, from the last tick that has sounded (0 when it is not running). */
  pulse(): number {
    const ctx = this.audio.context;
    if (this.timer === null || ctx === null) return 0;
    // `outputLatency` is missing in some browsers (then NaN here): no compensation.
    const latencySec = Number.isFinite(ctx.outputLatency) ? ctx.outputLatency : 0;
    const heardSec = ctx.currentTime - latencySec;
    for (let i = this.ticksSec.length - 1; i >= 0; i--) {
      const tick = this.ticksSec[i] ?? Number.POSITIVE_INFINITY;
      if (tick <= heardSec) return beatPulse(heardSec - tick);
    }
    return 0;
  }

  private schedule(): void {
    const ctx = this.audio.context;
    if (ctx === null) return;
    while (this.nextTickSec < ctx.currentTime + lookAheadSec) {
      this.tick(ctx, this.nextTickSec);
      this.nextTickSec += periodSec(this.bpm);
    }
  }

  private tick(ctx: AudioContext, atSec: number): void {
    this.ticksSec.push(atSec);
    if (this.ticksSec.length > 8) this.ticksSec.shift();
    if (!this.audio.enabled) return;
    const osc = ctx.createOscillator();
    const gain = ctx.createGain();
    osc.type = 'sine';
    osc.frequency.value = tickHz;
    gain.gain.setValueAtTime(0.0001, atSec);
    gain.gain.exponentialRampToValueAtTime(0.25, atSec + 0.005);
    gain.gain.exponentialRampToValueAtTime(0.0001, atSec + tickSec);
    osc.connect(gain).connect(ctx.destination);
    osc.start(atSec);
    osc.stop(atSec + tickSec + 0.02);
    if (this.onTempo && this.tailEnabled) this.tail(ctx, atSec, gain);
  }

  /** The same tick sent wet-only through a generated reverb, so it sounds as if it had reverb. */
  private tail(ctx: AudioContext, atSec: number, dry: GainNode): void {
    this.tailBuffer ??= impulse(ctx, tailSec);
    const convolver = ctx.createConvolver();
    convolver.buffer = this.tailBuffer;
    const wet = ctx.createGain();
    wet.gain.value = 0.6;
    dry.connect(convolver).connect(wet).connect(ctx.destination);
    // Free the nodes once the tail has died away.
    setTimeout(
      () => {
        wet.disconnect();
      },
      (atSec - ctx.currentTime + tailSec + 0.2) * 1000,
    );
  }
}

/** Exponentially decaying stereo noise, about `seconds` long. */
function impulse(ctx: AudioContext, seconds: number): AudioBuffer {
  const length = Math.round(ctx.sampleRate * seconds);
  const buffer = ctx.createBuffer(2, length, ctx.sampleRate);
  for (let c = 0; c < 2; c++) {
    const data = buffer.getChannelData(c);
    for (let i = 0; i < length; i++)
      data[i] = (Math.random() * 2 - 1) * Math.exp((-6 * i) / length);
  }
  return buffer;
}
