/**
 * Writes `sw.js` into the build output (SPEC 5.7), after Vite has copied `public/` and emitted the
 * bundle, so its list covers every file. Build only: the dev server has no service worker.
 */
import { createHash } from 'node:crypto';
import { readdirSync, readFileSync, writeFileSync } from 'node:fs';
import path from 'node:path';
import type { Plugin } from 'vite';
import { buildVersion, precacheList, renderServiceWorker } from './serviceWorker.ts';

/** Every file under `dir` with a digest of its content (the build version follows it). */
function listFiles(dir: string): [string, string][] {
  return readdirSync(dir, { recursive: true, withFileTypes: true })
    .filter((entry) => entry.isFile())
    .map((entry) => {
      const file = path.join(entry.parentPath, entry.name);
      const rel = path.relative(dir, file).replaceAll(path.sep, '/');
      return [rel, createHash('sha1').update(readFileSync(file)).digest('hex')];
    });
}

/** `precacheModels`: model paths under the output (e.g. `models/yolo26n-320.onnx`) to cache on install. */
export function pwaPlugin(options: { precacheModels: readonly string[] }): Plugin {
  let outDir = '';
  return {
    name: 'juggle-pwa',
    apply: 'build',
    configResolved(config) {
      outDir = path.resolve(config.root, config.build.outDir);
    },
    closeBundle: {
      order: 'post',
      handler() {
        const entries = listFiles(outDir).filter(([f]) => f !== 'sw.js');
        const missing = options.precacheModels.filter((m) => !entries.some(([f]) => f === m));
        if (missing.length > 0) {
          this.warn(
            `pwa: model not in the build, so not cached for offline: ${missing.join(', ')}`,
          );
        }
        const list = precacheList(
          entries.map(([f]) => f),
          options.precacheModels,
        );
        const version = buildVersion(entries);
        writeFileSync(path.join(outDir, 'sw.js'), renderServiceWorker(list, version));
      },
    },
  };
}
