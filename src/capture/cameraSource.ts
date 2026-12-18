import { LoadSupersededError, type FrameSource, type VideoInfo } from './frameSource';

type GetUserMedia = (constraints: MediaStreamConstraints) => Promise<MediaStream>;

/** Front-facing webcam (D10). 60 fps is preferred so physics gets as many samples as clips. */
export const cameraConstraints: MediaStreamConstraints = {
  audio: false,
  video: {
    facingMode: 'user',
    width: { ideal: 1280 },
    height: { ideal: 720 },
    frameRate: { ideal: 60 },
  },
};

/**
 * Dev-only: `?facing=environment` asks for the back camera (SPEC 9.2: does it give 60 fps on a
 * phone where the front camera gives 30?). Anything else is the front camera, `cameraConstraints`.
 */
function constraintsForPage(): MediaStreamConstraints {
  if (typeof location === 'undefined') return cameraConstraints;
  if (new URLSearchParams(location.search).get('facing') !== 'environment')
    return cameraConstraints;
  const video = cameraConstraints.video;
  if (typeof video !== 'object') return cameraConstraints;
  return { ...cameraConstraints, video: { ...video, facingMode: 'environment' } };
}

const defaultGetUserMedia: GetUserMedia = (constraints) => {
  // navigator.mediaDevices is undefined outside a secure context (https or localhost).
  if (typeof navigator.mediaDevices === 'undefined') {
    return Promise.reject(
      new Error('The camera needs a secure page: open the app via https or localhost.'),
    );
  }
  return navigator.mediaDevices.getUserMedia(constraints);
};

/** Turns getUserMedia's DOMException names into something the user can act on. */
export function cameraErrorMessage(err: unknown): string {
  const name = err instanceof Error ? err.name : '';
  switch (name) {
    case 'NotAllowedError':
      return 'Camera permission was denied. Allow camera access in the site settings and try again.';
    case 'NotFoundError':
    case 'OverconstrainedError':
      return 'No suitable camera was found.';
    case 'NotReadableError':
      return 'The camera could not be opened; it may be in use by another app.';
    default:
      return err instanceof Error ? err.message : String(err);
  }
}

/** Live camera in a hidden <video>. Frames stay on-device; nothing is sent anywhere. */
export class CameraSource implements FrameSource {
  readonly kind = 'camera';
  readonly video: HTMLVideoElement;
  private stream: MediaStream | null = null;
  /** Bumped by every start()/stop() so an older, still-pending start() can tell it lost. */
  private generation = 0;
  /** Called when the camera stops by itself (unplugged, permission revoked), not via stop(). */
  onEnded: (() => void) | null = null;

  constructor(
    video: HTMLVideoElement = document.createElement('video'),
    private readonly getUserMedia: GetUserMedia = defaultGetUserMedia,
  ) {
    this.video = video;
    this.video.muted = true;
    this.video.playsInline = true;
  }

  /** Requests the camera and resolves once frames are playing. */
  async start(): Promise<VideoInfo> {
    this.stop();
    const generation = this.generation;
    let stream: MediaStream;
    try {
      stream = await this.getUserMedia(constraintsForPage());
    } catch (err) {
      if (generation !== this.generation) throw new LoadSupersededError('camera');
      throw new Error(cameraErrorMessage(err), { cause: err });
    }
    if (generation !== this.generation) {
      stopTracks(stream); // stopped/restarted while the permission prompt was open
      throw new LoadSupersededError('camera');
    }
    this.stream = stream;
    for (const track of stream.getVideoTracks()) {
      track.addEventListener('ended', () => {
        // track.stop() doesn't fire `ended`, but a stale stream must not report anyway.
        if (generation === this.generation) this.onEnded?.();
      });
    }
    this.video.srcObject = stream;
    try {
      await this.video.play(); // resolves once playing, so videoWidth/Height are known
    } catch (err) {
      if (generation !== this.generation) throw new LoadSupersededError('camera');
      this.stop();
      // Not cameraErrorMessage: a play() NotAllowedError is autoplay policy, not permission.
      const detail = err instanceof Error ? ` (${err.message})` : '';
      throw new Error(`The camera started but its video could not be played${detail}.`, {
        cause: err,
      });
    }
    if (generation !== this.generation) throw new LoadSupersededError('camera');
    return {
      name: stream.getVideoTracks()[0]?.label || 'Camera',
      widthPx: this.video.videoWidth,
      heightPx: this.video.videoHeight,
      durationSec: Number.POSITIVE_INFINITY,
    };
  }

  /** Releases the camera (its light goes off) and cancels a pending start(). */
  stop(): void {
    this.generation++;
    if (this.stream !== null) stopTracks(this.stream);
    this.stream = null;
    this.video.pause();
    this.video.srcObject = null;
  }
}

function stopTracks(stream: MediaStream): void {
  for (const track of stream.getTracks()) track.stop();
}
