/// <reference types="vitest/config" />
import { defineConfig } from 'vite';
import { gitVersionPlugin } from './tools/gitVersion.ts';
import { labelerPlugin } from './tools/labelerPlugin.ts';
import { pwaPlugin } from './tools/pwaPlugin.ts';
import { fixturesDir, repoRoot, sharedDir } from './tools/repoPaths.ts';
import { roundLogPlugin } from './tools/roundLogPlugin.ts';
import { sharedAssetsPlugin } from './tools/sharedAssetsPlugin.ts';

export default defineConfig({
  // Dev-only API for labeler.html (SPEC 4.1). `vite build` only bundles index.html, so neither
  // the labeler page nor this API is ever part of a deployed build.
  plugins: [
    labelerPlugin(fixturesDir),
    // Dev-only: stores the track log of a round run with ?autolog (fixtures-private/logs/).
    roundLogPlugin(fixturesDir),
    gitVersionPlugin(repoRoot),
    sharedAssetsPlugin(sharedDir),
    // Offline use (SPEC 5.7). The model cached on install is the default one in src/detect/models.ts
    // (defaultModelId); the other models are cached when first used.
    pwaPlugin({ precacheModels: ['models/ball-416.onnx', 'models/ball-320.onnx'] }),
  ],
  // The dev server may also read these two folders, which are outside web/.
  server: { fs: { allow: [import.meta.dirname, sharedDir, fixturesDir] } },
  worker: { format: 'es' },
  test: {
    include: ['src/**/*.test.ts', 'test/**/*.test.ts', 'tools/**/*.test.ts'],
    environment: 'node',
  },
});
