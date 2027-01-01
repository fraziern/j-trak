import { describe, expect, it } from 'vitest';
import { DiscontinuityDetector } from './discontinuityDetector';

const frame = (i: number): number => i / 60;

describe('DiscontinuityDetector', () => {
  it('flags only the first frame of steady playback', () => {
    const d = new DiscontinuityDetector();
    expect(d.check(frame(0))).toBe(true);
    expect(d.check(frame(1))).toBe(false);
    expect(d.check(frame(2))).toBe(false);
  });

  it('a stale pre-seek frame after `seeking` does not clear the flag', () => {
    const d = new DiscontinuityDetector();
    d.check(frame(0));
    d.check(frame(1));
    d.onSeeking();
    expect(d.check(frame(2))).toBe(true); // pre-seek frame still in flight
    d.onSeeked();
    expect(d.check(frame(100))).toBe(true); // first real post-seek frame
    expect(d.check(frame(101))).toBe(false);
  });

  it('flags the post-seek frame even if it arrives before `seeked`', () => {
    const d = new DiscontinuityDetector();
    d.check(frame(0));
    d.onSeeking();
    expect(d.check(frame(100))).toBe(true);
    d.onSeeked();
    expect(d.check(frame(101))).toBe(true); // conservative extra flag is harmless
    expect(d.check(frame(102))).toBe(false);
  });

  it('flags media time going backwards (e.g. loop) without a seek event', () => {
    const d = new DiscontinuityDetector();
    d.check(frame(0));
    d.check(frame(300));
    expect(d.check(frame(0))).toBe(true);
    expect(d.check(frame(1))).toBe(false);
  });

  it('flags a large forward jump without a seek event, but not a few missed frames', () => {
    const d = new DiscontinuityDetector(0.5);
    d.check(frame(0));
    expect(d.check(frame(4))).toBe(false); // 3 missed callbacks: still continuous
    expect(d.check(frame(4 + 60))).toBe(true); // 1 s jump
  });

  it('counts every seek, including consecutive seeks while paused', () => {
    const d = new DiscontinuityDetector();
    d.check(frame(0)); // first frame after load: not an event
    for (const target of [100, 200, 300]) {
      // While paused, each seek presents exactly one (flagged) frame.
      d.onSeeking();
      d.onSeeked();
      expect(d.check(frame(target))).toBe(true);
    }
    expect(d.eventCount).toBe(3);
  });

  it('counts an unannounced jump once, and does not count the jump a seek causes', () => {
    const d = new DiscontinuityDetector();
    d.check(frame(0));
    d.check(frame(1));
    d.check(frame(0)); // loop back, no seek event
    expect(d.eventCount).toBe(1);
    d.onSeeking();
    d.check(frame(500)); // jump caused by the seek
    d.onSeeked();
    d.check(frame(501));
    d.check(frame(502));
    expect(d.eventCount).toBe(2);
  });

  it('a slider drag (many `seeking` before one `seeked`) counts as one seek', () => {
    const d = new DiscontinuityDetector();
    d.check(frame(0));
    for (let i = 1; i <= 20; i++) d.onSeeking();
    d.onSeeked();
    d.check(frame(200));
    expect(d.eventCount).toBe(1);
  });

  it('a drag whose seeks each complete (Chrome, local file) counts as one seek', () => {
    const d = new DiscontinuityDetector();
    d.check(frame(0));
    d.beginSeekGesture();
    for (const target of [100, 150, 200, 250]) {
      d.onSeeking();
      d.onSeeked();
      expect(d.check(frame(target))).toBe(true); // frames are still flagged
    }
    d.endSeekGesture();
    expect(d.eventCount).toBe(1);
    d.onSeeking(); // a later click is a new seek
    d.onSeeked();
    d.check(frame(400));
    expect(d.eventCount).toBe(2);
  });

  it('a gesture with no seek (pointer down and up on the thumb) counts nothing', () => {
    const d = new DiscontinuityDetector();
    d.check(frame(0));
    d.beginSeekGesture();
    d.endSeekGesture();
    expect(d.eventCount).toBe(0);
  });

  it('a gesture that starts during a running seek merges into it', () => {
    const d = new DiscontinuityDetector();
    d.check(frame(0));
    d.onSeeking(); // e.g. a keyboard seek still in progress
    d.beginSeekGesture();
    d.onSeeking();
    d.onSeeked();
    d.onSeeking();
    d.onSeeked();
    d.endSeekGesture();
    expect(d.eventCount).toBe(1);
  });

  it('reset() ends an active gesture', () => {
    const d = new DiscontinuityDetector();
    d.check(frame(0));
    d.beginSeekGesture();
    d.onSeeking();
    d.onSeeked();
    d.reset();
    d.check(frame(0));
    d.onSeeking();
    d.onSeeked();
    d.onSeeking();
    d.onSeeked();
    expect(d.eventCount).toBe(2);
  });

  it('a seek while playing counts once despite stale and pending flagged frames', () => {
    const d = new DiscontinuityDetector();
    d.check(frame(0));
    d.check(frame(1));
    d.onSeeking();
    d.check(frame(2)); // stale pre-seek frame
    d.check(frame(300)); // post-seek frame before `seeked`
    d.onSeeked();
    d.check(frame(301)); // pending: flagged, must not count as a jump
    d.check(frame(302));
    expect(d.eventCount).toBe(1);
  });

  it('a loop that fires seeking/seeked and then a backward frame counts once', () => {
    const d = new DiscontinuityDetector();
    d.check(frame(598)); // first frame (not an event), playing near the clip's end
    d.check(frame(599));
    d.onSeeking();
    d.onSeeked();
    expect(d.check(frame(0))).toBe(true);
    d.check(frame(1));
    expect(d.eventCount).toBe(1);
  });

  it('reset makes the next frame a discontinuity', () => {
    const d = new DiscontinuityDetector();
    d.check(frame(0));
    d.check(frame(1));
    d.onSeeking();
    d.reset();
    expect(d.eventCount).toBe(0);
    expect(d.check(frame(2))).toBe(true);
  });
});
