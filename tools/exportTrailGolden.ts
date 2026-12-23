/**
 * Writes `android/golden/trails.json`: every fill the web app's own `drawFeedbackTrails` makes for a few made-up
 * tracks, in each look the Android app has (all but Comet, 1), recorded by a stand-in for the canvas. The Kotlin test draws the same tracks and compares
 * (Android SPEC N8 slice 4). Run: `npx vite-node tools/exportTrailGolden.ts`.
 */
import { writeFileSync } from 'node:fs';
import { trailStyles } from '../src/game/trailShape';
import type { Track, TrailPoint } from '../src/track/trackManager';
import { drawFeedbackTrails } from '../src/ui/feedbackTrail';

type Fill = string | { from: number[]; to: number[]; stops: string[] };
interface Shape {
  points?: number[];
  circle?: number[];
  fill: Fill;
  additive: boolean;
}

/** Records the few canvas calls the trails use. */
class Recorder {
  shapes: Shape[] = [];
  fillStyle: Fill = '';
  globalCompositeOperation = 'source-over';
  private points: number[] = [];
  private circle: number[] | undefined;
  save(): void {}
  restore(): void {}
  closePath(): void {}
  beginPath(): void {
    this.points = [];
    this.circle = undefined;
  }
  moveTo(x: number, y: number): void {
    this.points.push(x, y);
  }
  lineTo(x: number, y: number): void {
    this.points.push(x, y);
  }
  arc(x: number, y: number, r: number): void {
    this.circle = [x, y, r];
  }
  fill(): void {
    const shape = this.circle === undefined ? { points: this.points } : { circle: this.circle };
    const additive = this.globalCompositeOperation === 'lighter';
    this.shapes.push({ ...shape, fill: this.fillStyle, additive });
  }
  createLinearGradient(x0: number, y0: number, x1: number, y1: number): Fill & object {
    const stops: string[] = [];
    const gradient = { from: [x0, y0], to: [x1, y1], stops };
    return Object.assign(gradient, {
      addColorStop: (_at: number, color: string) => void stops.push(color),
    });
  }
}

/** A throw at 60 fps: up, over the top and partly down, ending at `endSec`. */
function throwTrail(frames: number, endSec: number, gapAt = -1): TrailPoint[] {
  return Array.from({ length: frames }, (_, i) => {
    const t = i / 60;
    const p = {
      tSec: endSec - (frames - 1 - i) / 60,
      xPx: 400 + 310 * t,
      yPx: 600 - 1500 * t + 1700 * t * t,
    };
    return i === gapAt ? { ...p, gap: true } : p;
  });
}

const cases = [
  { name: 'red', hueDeg: 4, sizePx: 41, pulse: 0, trail: throwTrail(40, 12.35) },
  { name: 'pulsing', hueDeg: 275, sizePx: 33, pulse: 0.6, trail: throwTrail(34, 61.2) },
  { name: 'no color or size', hueDeg: null, sizePx: 0, pulse: 0.3, trail: throwTrail(50, 3.1) },
  { name: 'restarted', hueDeg: 220, sizePx: 25, pulse: 0, trail: throwTrail(40, 7.7, 30) },
  { name: 'too short', hueDeg: 120, sizePx: 60, pulse: 0, trail: throwTrail(40, 5, 39) },
];

const out = cases.map((c) => {
  const color = c.hueDeg === null ? null : ({ hueDeg: c.hueDeg } as Track['color']);
  const track = { status: 'active', coastSec: 0, sizePx: c.sizePx, color, trail: c.trail };
  const looks = trailStyles
    .filter((style) => style !== 1)
    .map((style) => {
      const ctx = new Recorder();
      drawFeedbackTrails(
        ctx as unknown as CanvasRenderingContext2D,
        { widthPx: 1280, heightPx: 720, mirrored: false },
        [track as unknown as Track],
        style,
        c.pulse,
      );
      return { style, shapes: ctx.shapes };
    });
  return { ...c, looks };
});

/** Coordinates to 1e-6 px: plenty to compare, and a third of the size. */
const rounded = (_key: string, v: unknown): unknown =>
  typeof v === 'number' ? Math.round(v * 1e6) / 1e6 : v;

writeFileSync(
  new URL('../android/golden/trails.json', import.meta.url),
  JSON.stringify({ cases: out }, rounded) + '\n',
);
