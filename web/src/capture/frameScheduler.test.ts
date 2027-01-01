// @vitest-environment happy-dom
import { describe, expect, it, vi } from 'vitest';
import { FrameScheduler, type FrameEvent } from './frameScheduler';

type Callback = (nowMs: number, metadata: VideoFrameCallbackMetadata) => void;

/** A <video> whose requestVideoFrameCallback is driven by the test via present(). */
function fakeVideo(): {
  video: HTMLVideoElement;
  present: (mediaTimeSec: number) => void;
  pendingCount: () => number;
} {
  const video = document.createElement('video');
  const callbacks = new Map<number, Callback>();
  let nextId = 1;
  let presented = 0;
  video.requestVideoFrameCallback = (cb: Callback): number => {
    const id = nextId++;
    callbacks.set(id, cb);
    return id;
  };
  video.cancelVideoFrameCallback = (id: number): void => {
    callbacks.delete(id);
  };
  const present = (mediaTimeSec: number): void => {
    presented++;
    const due = [...callbacks.values()];
    callbacks.clear();
    for (const cb of due) {
      cb(presented * 16.7, {
        mediaTime: mediaTimeSec,
        presentedFrames: presented,
        width: 1920,
        height: 1080,
        presentationTime: 0,
        expectedDisplayTime: 0,
      });
    }
  };
  return { video, present, pendingCount: () => callbacks.size };
}

describe('FrameScheduler', () => {
  it('emits one event per presented frame with media time and a first-frame discontinuity', () => {
    const { video, present } = fakeVideo();
    const scheduler = new FrameScheduler();
    const frames: FrameEvent[] = [];
    scheduler.onFrame((f) => frames.push(f));
    scheduler.start(video);
    present(0);
    present(1 / 60);
    expect(frames.map((f) => [f.frameIndex, f.mediaTimeSec, f.discontinuity])).toEqual([
      [0, 0, true],
      [1, 1 / 60, false],
    ]);
    expect(frames[1]?.widthPx).toBe(1920);
    expect(frames[1]?.playbackRate).toBe(1);
    video.playbackRate = 2;
    present(2 / 60);
    expect(frames[2]?.playbackRate).toBe(2);
  });

  it('flags the first post-seek frame even when a stale frame arrives after `seeking`', () => {
    const { video, present } = fakeVideo();
    const scheduler = new FrameScheduler();
    const flags: boolean[] = [];
    scheduler.onFrame((f) => flags.push(f.discontinuity));
    scheduler.start(video);
    present(0);
    present(1 / 60);
    video.dispatchEvent(new Event('seeking'));
    present(2 / 60); // stale pre-seek frame
    video.dispatchEvent(new Event('seeked'));
    present(10);
    present(10 + 1 / 60);
    expect(flags).toEqual([true, false, true, true, false]);
    expect(scheduler.discontinuityCount).toBe(1);
  });

  it('stop() cancels the pending callback and detaches seek listeners', () => {
    const { video, present, pendingCount } = fakeVideo();
    const scheduler = new FrameScheduler();
    const listener = vi.fn();
    scheduler.onFrame(listener);
    scheduler.start(video);
    scheduler.stop();
    expect(pendingCount()).toBe(0);
    present(0);
    expect(listener).not.toHaveBeenCalled();
  });

  it('restarting on a new clip resets the frame index and discontinuity', () => {
    const { video, present } = fakeVideo();
    const scheduler = new FrameScheduler();
    const frames: FrameEvent[] = [];
    scheduler.onFrame((f) => frames.push(f));
    scheduler.start(video);
    present(0);
    present(1 / 60);
    scheduler.start(video);
    expect(frames).toHaveLength(2);
    present(0);
    expect(frames[2]).toMatchObject({ frameIndex: 0, discontinuity: true });
  });

  it('keeps running if a listener throws, and stop() from inside a listener works', () => {
    const { video, present, pendingCount } = fakeVideo();
    const scheduler = new FrameScheduler();
    let calls = 0;
    scheduler.onFrame(() => {
      calls++;
      if (calls === 1) throw new Error('listener failure');
      scheduler.stop();
    });
    scheduler.start(video);
    expect(() => {
      present(0);
    }).toThrow('listener failure');
    expect(pendingCount()).toBe(1); // re-armed before the listener threw
    present(1 / 60);
    expect(calls).toBe(2);
    expect(pendingCount()).toBe(0); // stopped from inside the listener
  });
});
