/**
 * Writes the app icons (public/icon-192.png, icon-512.png): a dark square with an amber target
 * ring and a white center dot, kept inside the middle 60% so the same image works as a maskable
 * icon. Also writes the Android app's adaptive icon (in android/app/src/main/res/): the same
 * picture, with the thin green ring of that app's targets. Run with `node tools/makeIcons.ts` after a
 * change; the files are committed.
 */
import { mkdirSync, writeFileSync } from 'node:fs';
import path from 'node:path';
import { crc32, deflateSync } from 'node:zlib';
import { repoRoot } from './repoPaths.ts';

const bg = [7, 9, 12];
const amber = [255, 207, 90];
const white = [255, 255, 255];
const faint = [40, 34, 20]; // the fill inside the ring

// Radii as a share of the icon's width
const dotR = 0.07;
const ringInnerR = 0.2;
const ringOuterR = 0.3; // inside the 60% safe zone

function chunk(type: string, data: Uint8Array): Buffer {
  const out = Buffer.alloc(12 + data.length);
  out.writeUInt32BE(data.length, 0);
  out.write(type, 4, 'ascii');
  out.set(data, 8);
  out.writeUInt32BE(crc32(out.subarray(4, 8 + data.length)), 8 + data.length);
  return out;
}

/** The pixel colour at (x, y) in a size×size icon, by distance from the center (units of size). */
function shade(x: number, y: number, size: number): number[] {
  const d = Math.hypot(x - size / 2, y - size / 2) / size;
  if (d < dotR) return white;
  if (d > ringInnerR && d < ringOuterR) return amber;
  if (d <= ringInnerR) return faint;
  return bg;
}

function png(size: number): Buffer {
  const ss = 4; // supersampling for smooth edges
  const raw = Buffer.alloc(size * (size * 3 + 1));
  for (let y = 0; y < size; y++) {
    raw[y * (size * 3 + 1)] = 0; // filter: none
    for (let x = 0; x < size; x++) {
      const sum = [0, 0, 0];
      for (let sy = 0; sy < ss; sy++) {
        for (let sx = 0; sx < ss; sx++) {
          const c = shade(x + (sx + 0.5) / ss, y + (sy + 0.5) / ss, size);
          for (let i = 0; i < 3; i++) sum[i] = (sum[i] ?? 0) + (c[i] ?? 0);
        }
      }
      for (let i = 0; i < 3; i++) {
        raw[y * (size * 3 + 1) + 1 + x * 3 + i] = Math.round((sum[i] ?? 0) / (ss * ss));
      }
    }
  }
  const header = Buffer.alloc(13);
  header.writeUInt32BE(size, 0);
  header.writeUInt32BE(size, 4);
  header[8] = 8; // bit depth
  header[9] = 2; // RGB
  return Buffer.concat([
    Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
    chunk('IHDR', header),
    chunk('IDAT', deflateSync(raw, { level: 9 })),
    chunk('IEND', new Uint8Array()),
  ]);
}

const publicDir = path.resolve(import.meta.dirname, '..', 'public');
for (const size of [192, 512]) {
  writeFileSync(path.join(publicDir, `icon-${String(size)}.png`), png(size));
}

// Android's adaptive icon: a 108 dp canvas of which the launcher shows the middle 72 dp, so the web
// icon's full width maps to 72 dp.
const canvasDp = 108;
const shownDp = 72;
const green = [0, 224, 160]; // TARGET_COLOR in the Android app's LiveScreen.kt
const androidRingWidth = 0.05; // thin and unfilled, like the targets in play

const hex = (color: number[]): string =>
  '#' + color.map((v) => v.toString(16).padStart(2, '0').toUpperCase()).join('');

const dp = (share: number): string => String(Number((share * shownDp).toFixed(3)));

function circle(r: number, attributes: string): string {
  const d = dp(2 * r);
  const left = String(Number((canvasDp / 2 - r * shownDp).toFixed(3)));
  const arc = `a${dp(r)},${dp(r)} 0 1,0`;
  return `    <path
        android:pathData="M${left},${String(canvasDp / 2)} ${arc} ${d},0 ${arc} -${d},0"
        ${attributes} />
`;
}

const header = `<?xml version="1.0" encoding="utf-8"?>
<!-- Written by tools/makeIcons.ts: change it there. -->
`;

function vector(paths: string[]): string {
  const size = String(canvasDp);
  return `${header}<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="${size}dp"
    android:height="${size}dp"
    android:viewportWidth="${size}"
    android:viewportHeight="${size}">
${paths.join('')}</vector>
`;
}

const ring = circle(
  ringOuterR - androidRingWidth / 2,
  `android:strokeWidth="${dp(androidRingWidth)}"
        android:strokeColor="${hex(green)}"`,
);
const dot = circle(dotR, `android:fillColor="${hex(white)}"`);

const resDir = path.join(repoRoot, 'android/app/src/main/res');
const androidFiles = {
  'drawable/ic_launcher_foreground.xml': vector([ring, dot]),
  'values/ic_launcher_background.xml': `${header}<resources>
    <color name="ic_launcher_background">${hex(bg)}</color>
</resources>
`,
  'mipmap-anydpi/ic_launcher.xml': `${header}<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
    <monochrome android:drawable="@drawable/ic_launcher_foreground" />
</adaptive-icon>
`,
};
for (const [name, xml] of Object.entries(androidFiles)) {
  const file = path.join(resDir, name);
  mkdirSync(path.dirname(file), { recursive: true });
  writeFileSync(file, xml);
}
