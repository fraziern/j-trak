// @vitest-environment happy-dom
import { afterEach, describe, expect, it, vi } from 'vitest';
import { CameraSource, cameraErrorMessage } from './cameraSource';
import { LoadSupersededError } from './frameSource';

interface FakeStream {
  stream: MediaStream;
  stop: ReturnType<typeof vi.fn>;
  track: EventTarget;
}

function fakeStream(label = 'Front Camera'): FakeStream {
  const stop = vi.fn();
  const track = Object.assign(new EventTarget(), { label, stop });
  const stream = {
    getTracks: () => [track],
    getVideoTracks: () => [track],
  } as unknown as MediaStream;
  return { stream, stop, track };
}

function makeVideo(): HTMLVideoElement {
  const video = document.createElement('video');
  vi.spyOn(video, 'play').mockResolvedValue(undefined);
  vi.spyOn(video, 'pause').mockImplementation(() => undefined);
  Object.defineProperty(video, 'videoWidth', { value: 1280, configurable: true });
  Object.defineProperty(video, 'videoHeight', { value: 720, configurable: true });
  // happy-dom may not implement srcObject; a plain property is enough here.
  Object.defineProperty(video, 'srcObject', { value: null, writable: true, configurable: true });
  return video;
}

function domError(name: string): Error {
  const err = new Error(name);
  err.name = name;
  return err;
}

afterEach(() => {
  vi.restoreAllMocks();
});

describe('CameraSource', () => {
  it('starts the stream and resolves with the camera info', async () => {
    const { stream } = fakeStream();
    const video = makeVideo();
    const source = new CameraSource(video, () => Promise.resolve(stream));
    await expect(source.start()).resolves.toEqual({
      name: 'Front Camera',
      widthPx: 1280,
      heightPx: 720,
      durationSec: Number.POSITIVE_INFINITY,
    });
    expect(video.srcObject).toBe(stream);
  });

  it('asks for the front camera, preferring 60 fps', async () => {
    const getUserMedia = vi.fn(() => Promise.resolve(fakeStream().stream));
    await new CameraSource(makeVideo(), getUserMedia).start();
    expect(getUserMedia).toHaveBeenCalledWith(
      expect.objectContaining({
        audio: false,
        video: expect.objectContaining({ facingMode: 'user', frameRate: { ideal: 60 } }) as unknown,
      }),
    );
  });

  it('stop() releases the camera tracks and detaches the stream', async () => {
    const { stream, stop } = fakeStream();
    const video = makeVideo();
    const source = new CameraSource(video, () => Promise.resolve(stream));
    await source.start();
    source.stop();
    expect(stop).toHaveBeenCalled();
    expect(video.srcObject).toBeNull();
  });

  it('stop() during the permission prompt rejects as superseded and releases the late stream', async () => {
    const { stream, stop } = fakeStream();
    let grant: (s: MediaStream) => void = () => undefined;
    const source = new CameraSource(
      makeVideo(),
      () =>
        new Promise<MediaStream>((resolve) => {
          grant = resolve;
        }),
    );
    const pending = source.start();
    source.stop();
    grant(stream);
    await expect(pending).rejects.toBeInstanceOf(LoadSupersededError);
    expect(stop).toHaveBeenCalled();
  });

  it('stop() while play() is pending rejects as superseded and releases the camera', async () => {
    const { stream, stop } = fakeStream();
    const video = makeVideo();
    let playing: () => void = () => undefined;
    vi.spyOn(video, 'play').mockImplementation(
      () =>
        new Promise<void>((resolve) => {
          playing = resolve;
        }),
    );
    const source = new CameraSource(video, () => Promise.resolve(stream));
    const pending = source.start();
    await vi.waitFor(() => {
      expect(video.srcObject).toBe(stream);
    });
    source.stop();
    playing();
    await expect(pending).rejects.toBeInstanceOf(LoadSupersededError);
    expect(stop).toHaveBeenCalled();
    expect(video.srcObject).toBeNull();
  });

  it('a second start() supersedes the first and keeps only its own stream', async () => {
    const first = fakeStream('first');
    const second = fakeStream('second');
    const streams = [first.stream, second.stream];
    const video = makeVideo();
    const source = new CameraSource(video, () => Promise.resolve(streams.shift() as MediaStream));
    const a = source.start();
    const b = source.start();
    await expect(a).rejects.toBeInstanceOf(LoadSupersededError);
    await expect(b).resolves.toMatchObject({ name: 'second' });
    expect(first.stop).toHaveBeenCalled();
    expect(second.stop).not.toHaveBeenCalled();
    expect(video.srcObject).toBe(second.stream);
  });

  it('reports a track that ends by itself, but not one from a stopped stream', async () => {
    const live = fakeStream();
    const source = new CameraSource(makeVideo(), () => Promise.resolve(live.stream));
    const onEnded = vi.fn();
    source.onEnded = onEnded;
    await source.start();
    live.track.dispatchEvent(new Event('ended'));
    expect(onEnded).toHaveBeenCalledTimes(1);
    source.stop();
    live.track.dispatchEvent(new Event('ended'));
    expect(onEnded).toHaveBeenCalledTimes(1);
  });

  it('a play() failure is not reported as a permission problem', async () => {
    const video = makeVideo();
    vi.spyOn(video, 'play').mockRejectedValue(domError('NotAllowedError'));
    const source = new CameraSource(video, () => Promise.resolve(fakeStream().stream));
    await expect(source.start()).rejects.toThrow(/could not be played/);
  });

  it('a denied permission rejects with an actionable message', async () => {
    const source = new CameraSource(makeVideo(), () => Promise.reject(domError('NotAllowedError')));
    await expect(source.start()).rejects.toThrow(/permission was denied/);
  });

  it('a failing play() releases the camera', async () => {
    const { stream, stop } = fakeStream();
    const video = makeVideo();
    vi.spyOn(video, 'play').mockRejectedValue(domError('AbortError'));
    const source = new CameraSource(video, () => Promise.resolve(stream));
    await expect(source.start()).rejects.toThrow();
    expect(stop).toHaveBeenCalled();
    expect(video.srcObject).toBeNull();
  });
});

describe('cameraErrorMessage', () => {
  it('maps the common getUserMedia errors', () => {
    expect(cameraErrorMessage(domError('NotFoundError'))).toMatch(/No suitable camera/);
    expect(cameraErrorMessage(domError('NotReadableError'))).toMatch(/in use/);
    expect(cameraErrorMessage(new Error('boom'))).toBe('boom');
  });
});
