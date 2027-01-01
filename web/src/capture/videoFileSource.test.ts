// @vitest-environment happy-dom
import { afterEach, describe, expect, it, vi } from 'vitest';
import { LoadSupersededError } from './frameSource';
import { VideoFileSource } from './videoFileSource';

function makeSource(): { source: VideoFileSource; video: HTMLVideoElement } {
  const video = document.createElement('video');
  vi.spyOn(video, 'load').mockImplementation(() => undefined);
  Object.defineProperty(video, 'videoWidth', { value: 1920, configurable: true });
  Object.defineProperty(video, 'videoHeight', { value: 1080, configurable: true });
  Object.defineProperty(video, 'duration', { value: 12.5, configurable: true });
  return { source: new VideoFileSource(video), video };
}

afterEach(() => {
  vi.restoreAllMocks();
});

describe('VideoFileSource', () => {
  it('resolves with the clip info on loadeddata', async () => {
    const { source, video } = makeSource();
    const pending = source.loadUrl('/fixtures-private/a.mp4');
    video.dispatchEvent(new Event('loadeddata'));
    await expect(pending).resolves.toEqual({
      name: 'a.mp4',
      widthPx: 1920,
      heightPx: 1080,
      durationSec: 12.5,
    });
  });

  it('rejects a pending load as superseded when a newer load starts', async () => {
    const { source, video } = makeSource();
    const first = source.loadUrl('/a.mp4');
    const second = source.loadUrl('/b.mp4');
    video.dispatchEvent(new Event('loadeddata'));
    await expect(first).rejects.toBeInstanceOf(LoadSupersededError);
    await expect(second).resolves.toMatchObject({ name: 'b.mp4' });
  });

  it('an error during the newer load rejects only the newer load with a load error', async () => {
    const { source, video } = makeSource();
    const first = source.loadUrl('/a.mp4');
    const second = source.loadUrl('/b.mp4');
    video.dispatchEvent(new Event('error'));
    await expect(first).rejects.toBeInstanceOf(LoadSupersededError);
    await expect(second).rejects.toThrow('Could not load "b.mp4"');
  });

  it('loadFile and dispose also supersede a pending load', async () => {
    const { source } = makeSource();
    vi.spyOn(URL, 'createObjectURL').mockReturnValue('blob:test');
    const revokeSpy = vi.spyOn(URL, 'revokeObjectURL').mockImplementation(() => undefined);
    const fromUrl = source.loadUrl('/a.mp4');
    const fromFile = source.loadFile(new File([], 'b.mp4'));
    await expect(fromUrl).rejects.toBeInstanceOf(LoadSupersededError);
    vi.spyOn(source.video, 'pause').mockImplementation(() => undefined);
    source.dispose();
    await expect(fromFile).rejects.toBeInstanceOf(LoadSupersededError);
    expect(revokeSpy).toHaveBeenCalledWith('blob:test');
  });

  it('stop() cancels a pending load and clears the half-loaded clip', async () => {
    const { source, video } = makeSource();
    vi.spyOn(video, 'pause').mockImplementation(() => undefined);
    const pending = source.loadUrl('/a.mp4');
    source.stop();
    await expect(pending).rejects.toBeInstanceOf(LoadSupersededError);
    expect(video.hasAttribute('src')).toBe(false);
  });

  it('stop() after a finished load only pauses, keeping the clip', async () => {
    const { source, video } = makeSource();
    const pauseSpy = vi.spyOn(video, 'pause').mockImplementation(() => undefined);
    const pending = source.loadUrl('/a.mp4');
    video.dispatchEvent(new Event('loadeddata'));
    await pending;
    source.stop();
    expect(pauseSpy).toHaveBeenCalled();
    expect(video.getAttribute('src')).toBe('/a.mp4');
  });

  it('removes its listeners once settled, so later events do nothing', async () => {
    const { source, video } = makeSource();
    const pending = source.loadUrl('/a.mp4');
    video.dispatchEvent(new Event('loadeddata'));
    await pending;
    const removeSpy = vi.spyOn(video, 'removeEventListener');
    video.dispatchEvent(new Event('error'));
    expect(removeSpy).not.toHaveBeenCalled();
  });
});
