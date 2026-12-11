import type { ArcadeKind } from '../game/arcade';
import type { AudioFeedback } from './audioFeedback';

/** The popup sounds, plus `misses` for a missed throw. */
type SoundKind = ArcadeKind | 'misses';

/** The sound effects, one per popup kind: `tosses.mp3`, `streak.mp3`, `groove.mp3` (.ogg and .wav work too). */
const extensions = ['mp3', 'ogg', 'wav'];

/**
 * `public/sounds/<kind>.<ext>`, tried in order; a missing file means that popup is silent. With a
 * `variant` (the dev-only `?sounds=<name>` URL option) `public/sounds/<name>/` is tried first, so a
 * folder can hold just the sounds being tried and the rest come from the default ones.
 */
function candidates(kind: SoundKind, variant: string | null): string[] {
  const dirs = variant === null ? [''] : [`${variant}/`, ''];
  return dirs.flatMap((dir) =>
    extensions.map((ext) => `${import.meta.env.BASE_URL}sounds/${dir}${kind}.${ext}`),
  );
}

/** Decoded effects, loaded the first time one is wanted (after the audio unlock). */
export class SoundPack {
  private buffers = new Map<SoundKind, AudioBuffer | null>();
  private loading = new Set<SoundKind>();

  constructor(
    private readonly audio: AudioFeedback,
    private readonly variant: string | null = null,
  ) {}

  /** Starts fetching every effect; safe to call again. */
  preload(): void {
    for (const kind of ['tosses', 'streak', 'groove', 'misses'] as const) void this.load(kind);
  }

  /** Plays the effect. Returns false when it cannot (still loading, or no file), so a caller can fall back. */
  play(kind: SoundKind): boolean {
    const ctx = this.audio.context;
    if (!this.audio.enabled || ctx === null) return true; // silent on purpose: no fallback either
    const buffer = this.buffers.get(kind);
    if (buffer === undefined) {
      void this.load(kind);
      return false;
    }
    if (buffer === null) return false;
    const source = ctx.createBufferSource();
    source.buffer = buffer;
    source.connect(ctx.destination);
    source.start();
    return true;
  }

  private async load(kind: SoundKind): Promise<void> {
    const ctx = this.audio.context;
    if (ctx === null || this.loading.has(kind) || this.buffers.has(kind)) return;
    this.loading.add(kind);
    try {
      for (const url of candidates(kind, this.variant)) {
        try {
          const response = await fetch(url);
          const type = response.headers.get('content-type') ?? '';
          if (!response.ok || type.includes('text/html')) continue; // a dev server answers a miss with the page
          this.buffers.set(kind, await ctx.decodeAudioData(await response.arrayBuffer()));
          return;
        } catch {
          // Not this one: try the next.
        }
      }
      this.buffers.set(kind, null);
    } finally {
      this.loading.delete(kind);
    }
  }
}
