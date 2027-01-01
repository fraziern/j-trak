import { mkdtemp, mkdir, readFile, rm, writeFile } from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import { build, createServer } from 'vite';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { sharedAssetsPlugin } from './sharedAssetsPlugin';

let dir = '';
let root = '';
let shared = '';

beforeEach(async () => {
  dir = await mkdtemp(path.join(os.tmpdir(), 'shared-assets-'));
  root = path.join(dir, 'web');
  shared = path.join(dir, 'shared');
  for (const d of [root, path.join(shared, 'models', 'sub'), path.join(shared, 'sounds')])
    await mkdir(d, { recursive: true });
  await writeFile(path.join(root, 'index.html'), '<!doctype html><title>app page</title>');
  await writeFile(path.join(shared, 'models', 'a.onnx'), 'model bytes');
  await writeFile(path.join(shared, 'sounds', 'b.wav'), 'sound bytes');
  await writeFile(path.join(dir, 'secret.txt'), 'secret');
});
afterEach(async () => {
  await rm(dir, { recursive: true, force: true });
});

const config = (): object => ({
  root,
  configFile: false,
  logLevel: 'silent',
  plugins: [sharedAssetsPlugin(shared)],
});

describe('sharedAssetsPlugin', () => {
  it('copies the models and sounds into the build', async () => {
    await build(config());
    const read = (f: string): Promise<string> => readFile(path.join(root, 'dist', f), 'utf8');
    expect(await read('models/a.onnx')).toBe('model bytes');
    expect(await read('sounds/b.wav')).toBe('sound bytes');
  });

  it('serves them in dev, with ranges and queries, and nothing else', async () => {
    const server = await createServer({
      ...config(),
      server: { port: 0, host: '127.0.0.1', ws: false, fs: { allow: [root, shared] } },
    });
    try {
      await server.listen();
      const address = server.httpServer?.address();
      if (address === null || typeof address !== 'object') throw new Error('no port');
      const get = (url: string, headers = {}): Promise<Response> =>
        fetch(`http://127.0.0.1:${String(address.port)}${url}`, { headers });

      expect(await (await get('/models/a.onnx?v=1')).text()).toBe('model bytes');
      const part = await get('/sounds/b.wav', { Range: 'bytes=0-4' });
      expect(part.status).toBe(206);
      expect(await part.text()).toBe('sound');
      // A missing file, a folder and a path out of the folder are left to Vite.
      for (const url of ['/models/none.onnx', '/models/sub', '/models/..%2F..%2Fsecret.txt'])
        expect(await (await get(url)).text(), url).not.toMatch(/bytes|secret/);
    } finally {
      await server.close();
    }
  });
});
