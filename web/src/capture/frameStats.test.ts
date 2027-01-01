import { describe, expect, it } from 'vitest';
import { FrameStats, type FrameSample } from './frameStats';

/** Frames of a clip at `clipFps`, played at `rate`, one callback per presented frame. */
function play(
  stats: FrameStats,
  opts: {
    clipFps: number;
    rate?: number;
    frames: number;
    startFrame?: number;
    startMs?: number;
    /** presentedFrames of the first frame; the compositor counter never jumps on seek. */
    startPresented?: number;
  },
): FrameSample {
  const rate = opts.rate ?? 1;
  const start = opts.startFrame ?? 0;
  const startMs = opts.startMs ?? 0;
  const startPresented = opts.startPresented ?? start + 1;
  let sample: FrameSample = {
    nowMs: 0,
    mediaTimeSec: 0,
    presentedFrames: 0,
    playbackRate: rate,
    discontinuity: false,
  };
  for (let i = 0; i < opts.frames; i++) {
    const frame = start + i;
    sample = {
      nowMs: startMs + (i * 1000) / (opts.clipFps * rate),
      mediaTimeSec: frame / opts.clipFps,
      presentedFrames: startPresented + i,
      playbackRate: rate,
      discontinuity: false,
    };
    stats.add(sample);
  }
  return sample;
}

describe('FrameStats', () => {
  it('reports zeros before enough frames', () => {
    const stats = new FrameStats();
    expect(stats.snapshot()).toEqual({
      captureFps: 0,
      clipFps: 0,
      missedFrames: 0,
    });
  });

  it('measures capture and clip fps at 1x', () => {
    const stats = new FrameStats();
    play(stats, { clipFps: 59.7, frames: 120 });
    const s = stats.snapshot();
    expect(s.captureFps).toBeCloseTo(59.7, 1);
    expect(s.clipFps).toBeCloseTo(59.7, 1);
    expect(s.missedFrames).toBe(0);
  });

  it('capture fps follows playback rate; clip fps does not', () => {
    const stats = new FrameStats();
    play(stats, { clipFps: 60, rate: 0.5, frames: 120 });
    const s = stats.snapshot();
    expect(s.captureFps).toBeCloseTo(30, 1);
    expect(s.clipFps).toBeCloseTo(60, 1);
  });

  it('counts frames presented but missed by the callback, without skewing clip fps', () => {
    const stats = new FrameStats();
    const fps = 60;
    for (let frame = 0; frame < 60; frame++) {
      if (frame % 10 === 5) continue; // callback missed every 10th frame
      stats.add({
        nowMs: (frame * 1000) / fps,
        mediaTimeSec: frame / fps,
        presentedFrames: frame + 1,
        playbackRate: 1,
        discontinuity: false,
      });
    }
    const s = stats.snapshot();
    expect(s.missedFrames).toBe(6);
    expect(s.clipFps).toBeCloseTo(60, 1);
  });

  it('does not count a seek as missed frames and restarts the rate windows', () => {
    const stats = new FrameStats();
    const last = play(stats, { clipFps: 60, frames: 60 });
    stats.add({
      nowMs: last.nowMs + 500,
      mediaTimeSec: 30,
      presentedFrames: last.presentedFrames + 1,
      playbackRate: 1,
      discontinuity: true,
    });
    const afterSeek = stats.snapshot();
    expect(afterSeek.captureFps).toBe(0);
    expect(afterSeek.missedFrames).toBe(0);
    expect(afterSeek.clipFps).toBeCloseTo(60, 1); // same clip: clip-fps history is kept
    play(stats, {
      clipFps: 60,
      frames: 30,
      startFrame: 1801,
      startMs: last.nowMs + 600,
      startPresented: last.presentedFrames + 2,
    });
    expect(stats.snapshot().missedFrames).toBe(0);
  });

  it('capture fps only uses the recent wall-clock window', () => {
    const stats = new FrameStats(1000);
    play(stats, { clipFps: 60, rate: 0.25, frames: 30 }); // 15 fps for 2 s
    play(stats, { clipFps: 60, frames: 120, startFrame: 30, startMs: 2000 }); // then 60 fps
    expect(stats.snapshot().captureFps).toBeCloseTo(60, 0);
  });

  it('clip fps stays within ±1 on a jittery variable-frame-rate phone clip', () => {
    const stats = new FrameStats();
    // Intervals alternate 16.76–17.07 ms (≈ 58.6–59.7 fps), as in the recorded fixtures.
    const intervalsMs = [16.76, 17.06, 16.87, 17.07, 16.76];
    let tMs = 0;
    for (let i = 0; i < 300; i++) {
      tMs += intervalsMs[i % intervalsMs.length] ?? 16.9;
      stats.add({
        nowMs: tMs,
        mediaTimeSec: tMs / 1000,
        presentedFrames: i + 1,
        playbackRate: 1,
        discontinuity: false,
      });
    }
    const trueFps = 1000 / (intervalsMs.reduce((a, b) => a + b) / intervalsMs.length);
    const s = stats.snapshot();
    expect(Math.abs(s.clipFps - trueFps)).toBeLessThan(1);
    expect(Math.abs(s.captureFps - trueFps)).toBeLessThan(1);
  });

  it('ignores clip-fps samples above 1x, where the display skips frames', () => {
    const stats = new FrameStats();
    play(stats, { clipFps: 60, frames: 60 });
    // 2x on a 60 Hz display: one presented frame per 2 media frames, no missed callbacks.
    for (let i = 0; i < 120; i++) {
      stats.add({
        nowMs: 2000 + (i * 1000) / 60,
        mediaTimeSec: 1 + (i * 2) / 60,
        presentedFrames: 61 + i,
        playbackRate: 2,
        discontinuity: false,
      });
    }
    const s = stats.snapshot();
    expect(s.clipFps).toBeCloseTo(60, 1);
    expect(s.missedFrames).toBe(0);
  });

  it('restartCaptureWindow drops the paused gap from capture fps', () => {
    const stats = new FrameStats(1000);
    const last = play(stats, { clipFps: 60, frames: 30 }); // 0.5 s of playback
    // Pause for 0.6 s, then resume: without a restart the window spans the gap.
    stats.restartCaptureWindow();
    play(stats, {
      clipFps: 60,
      frames: 10,
      startFrame: 30,
      startMs: last.nowMs + 600,
      startPresented: last.presentedFrames + 1,
    });
    expect(stats.snapshot().captureFps).toBeCloseTo(60, 0);
    expect(stats.snapshot().missedFrames).toBe(0);
  });

  it('reset clears missed frames', () => {
    const stats = new FrameStats();
    stats.add({
      nowMs: 0,
      mediaTimeSec: 0,
      presentedFrames: 1,
      playbackRate: 1,
      discontinuity: false,
    });
    stats.add({
      nowMs: 50,
      mediaTimeSec: 0.05,
      presentedFrames: 4,
      playbackRate: 1,
      discontinuity: false,
    });
    expect(stats.snapshot().missedFrames).toBe(2);
    stats.reset();
    expect(stats.snapshot().missedFrames).toBe(0);
  });
});
