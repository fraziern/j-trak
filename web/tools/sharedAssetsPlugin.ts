/**
 * The models and sounds are in shared/, since the Android app uses the same files. This serves them
 * at `models/` and `sounds/` in dev and copies them into the build, as if they were in public/.
 */
import { cpSync } from 'node:fs';
import path from 'node:path';
import type { Plugin } from 'vite';
import { serveFolder } from './serveFolder.ts';

const folders = ['models', 'sounds'];

export function sharedAssetsPlugin(sharedDir: string): Plugin {
  let outDir = '';
  let isBuild = false;
  return {
    name: 'juggle-shared-assets',
    configResolved(config) {
      outDir = path.resolve(config.root, config.build.outDir);
      isBuild = config.command === 'build';
    },
    configureServer(server) {
      for (const f of folders) {
        server.middlewares.use(serveFolder(path.join(sharedDir, f), `/${f}/`));
      }
    },
    // Before closeBundle, where pwaPlugin lists the output for offline use.
    writeBundle() {
      if (!isBuild) return;
      for (const f of folders) {
        cpSync(path.join(sharedDir, f), path.join(outDir, f), { recursive: true });
      }
    },
  };
}
