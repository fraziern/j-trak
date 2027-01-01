import { LoadSupersededError, type FrameSource, type VideoInfo } from './frameSource';

const mediaErrSrcNotSupported = 4; // MediaError.MEDIA_ERR_SRC_NOT_SUPPORTED

/**
 * Plays a local video file (or, in dev, a same-origin URL) in a hidden <video> element.
 * Frames are drawn elsewhere; this class only owns loading and the element's lifecycle.
 * Only the most recent load can resolve: starting a new load rejects any pending one
 * with LoadSupersededError.
 */
export class VideoFileSource implements FrameSource {
  readonly kind = 'file';
  readonly video: HTMLVideoElement;
  private objectUrl: string | null = null;
  private cancelPendingLoad: (() => void) | null = null;

  constructor(video: HTMLVideoElement = document.createElement('video')) {
    this.video = video;
    this.video.muted = true;
    this.video.playsInline = true;
    this.video.preload = 'auto';
  }

  loadFile(file: File): Promise<VideoInfo> {
    this.cancelPendingLoad?.();
    this.revokeObjectUrl();
    this.objectUrl = URL.createObjectURL(file);
    return this.load(this.objectUrl, file.name);
  }

  loadUrl(url: string): Promise<VideoInfo> {
    this.cancelPendingLoad?.();
    this.revokeObjectUrl();
    return this.load(url, url.split('/').pop() ?? url);
  }

  stop(): void {
    const cancel = this.cancelPendingLoad;
    this.video.pause();
    if (cancel !== null) {
      // Don't leave a half-loaded clip in the element that nobody knows about.
      cancel();
      this.video.removeAttribute('src');
      this.video.load();
      this.revokeObjectUrl();
    }
  }

  dispose(): void {
    this.cancelPendingLoad?.();
    this.video.pause();
    this.video.removeAttribute('src');
    this.video.load();
    this.revokeObjectUrl();
  }

  private load(src: string, name: string): Promise<VideoInfo> {
    const video = this.video;
    return new Promise<VideoInfo>((resolve, reject) => {
      const cleanup = (): void => {
        video.removeEventListener('loadeddata', onLoaded);
        video.removeEventListener('error', onError);
        if (this.cancelPendingLoad === cancel) this.cancelPendingLoad = null;
      };
      const cancel = (): void => {
        cleanup();
        reject(new LoadSupersededError(name));
      };
      const onLoaded = (): void => {
        cleanup();
        resolve({
          name,
          widthPx: video.videoWidth,
          heightPx: video.videoHeight,
          durationSec: video.duration,
        });
      };
      const onError = (): void => {
        cleanup();
        const hint =
          video.error?.code === mediaErrSrcNotSupported
            ? ' The format or codec is not supported by this browser (e.g. HEVC/H.265 .mov); try H.264 .mp4 or .webm.'
            : '';
        reject(new Error(`Could not load "${name}".${hint}`));
      };
      this.cancelPendingLoad = cancel;
      video.addEventListener('loadeddata', onLoaded);
      video.addEventListener('error', onError);
      video.src = src;
      video.load();
    });
  }

  private revokeObjectUrl(): void {
    if (this.objectUrl !== null) {
      URL.revokeObjectURL(this.objectUrl);
      this.objectUrl = null;
    }
  }
}
