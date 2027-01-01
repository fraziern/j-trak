/**
 * Dev-server API for the ball labeler (SPEC 4.1) and the peak labeler (SPEC 3.7): lists clips in
 * fixtures-private/ and saves labels, frame images and ground-truth peaks there. Runs only under `vite` (dev), never in a build; refuses
 * anything but same-origin requests from this machine. Nothing leaves the PC.
 */
import { mkdir, readFile, readdir, rename, rm, writeFile } from 'node:fs/promises';
import type { IncomingMessage, ServerResponse } from 'node:http';
import path from 'node:path';
import type { Plugin } from 'vite';
import { serveFolder } from './serveFolder.ts';

export const apiPrefix = '/__labeler/api/';
const maxJsonBytes = 20 * 1024 * 1024;
const maxImageBytes = 20 * 1024 * 1024;

/** Clip file names we serve: no paths, spaces allowed (recorders write them); MP4/MOV, whose frame index the labeler reads. */
export function isClipName(name: string): boolean {
  return /^\w[\w. -]*\.(mp4|mov|m4v)$/i.test(name) && !name.includes('..');
}

/** Where a clip lives: `train/` and `test/` under fixtures-private/ (test clips never train), or loose in it. */
export type ClipSet = 'train' | 'test' | 'unsorted';
const clipFolders: readonly [ClipSet, string][] = [
  ['train', 'train'],
  ['test', 'test'],
  ['unsorted', ''],
];

/** Every clip file in fixtures-private/ with its set; the first folder wins if a name repeats. */
export async function listClipFiles(
  fixturesDir: string,
): Promise<{ name: string; set: ClipSet; file: string }[]> {
  const found = new Map<string, { name: string; set: ClipSet; file: string }>();
  for (const [set, folder] of clipFolders) {
    const dir = path.join(fixturesDir, folder);
    for (const name of await readdir(dir).catch(() => [] as string[])) {
      if (isClipName(name) && !found.has(name))
        found.set(name, { name, set, file: path.join(dir, name) });
    }
  }
  return [...found.values()].sort((a, b) => a.name.localeCompare(b.name));
}

/** The /fixtures-private/ URL path of a clip given by name only: `/fixtures-private/<name>`. */
export function flatClipName(urlPath: string): string | null {
  const m = /^\/fixtures-private\/([^/]+)$/.exec(urlPath);
  if (m?.[1] === undefined) return null;
  try {
    const name = decodeURIComponent(m[1]);
    return isClipName(name) ? name : null;
  } catch {
    return null;
  }
}

export function isFrameKey(key: string): boolean {
  return /^\d{10}$/.test(key);
}

export function clipStem(clip: string): string {
  return clip.replace(/\.[^.]+$/, '');
}

export type Route =
  | { kind: 'clips' }
  | { kind: 'labels'; clip: string }
  | { kind: 'peaks'; clip: string }
  | { kind: 'frame'; clip: string; key: string };

/** Parses the path after apiPrefix; null if it isn't a valid route. */
export function parseRoute(rest: string): Route | null {
  const parts = rest.split('/').map((p) => {
    try {
      return decodeURIComponent(p);
    } catch {
      return '\0';
    }
  });
  if (parts.length === 1 && parts[0] === 'clips') return { kind: 'clips' };
  const [kind, clip, key] = parts;
  if (kind === 'labels' && parts.length === 2 && clip !== undefined && isClipName(clip)) {
    return { kind: 'labels', clip };
  }
  if (kind === 'peaks' && parts.length === 2 && clip !== undefined && isClipName(clip)) {
    return { kind: 'peaks', clip };
  }
  if (
    kind === 'frame' &&
    parts.length === 3 &&
    clip !== undefined &&
    key !== undefined &&
    isClipName(clip) &&
    isFrameKey(key)
  ) {
    return { kind: 'frame', clip, key };
  }
  return null;
}

/** Only same-origin requests from a loopback address (also if the server is started with --host). */
export function isAllowedRequest(req: {
  headers: Record<string, string | string[] | undefined>;
  remoteAddress: string | undefined;
}): boolean {
  const addr = req.remoteAddress ?? '';
  const loopback = addr === '::1' || addr.startsWith('127.') || addr.startsWith('::ffff:127.');
  return (
    loopback && req.headers['sec-fetch-site'] === 'same-origin' && req.headers['x-labeler'] === '1'
  );
}

export async function readBody(req: IncomingMessage, maxBytes: number): Promise<Buffer> {
  const chunks: Buffer[] = [];
  let size = 0;
  for await (const chunk of req as AsyncIterable<Buffer>) {
    size += chunk.length;
    if (size > maxBytes) throw new HttpError(413, 'Too large');
    chunks.push(chunk);
  }
  return Buffer.concat(chunks);
}

export class HttpError extends Error {
  constructor(
    readonly status: number,
    message: string,
  ) {
    super(message);
  }
}

/** Writes via a temp file so a crash never leaves a half-written labels file. */
export async function writeAtomic(file: string, data: Buffer | string): Promise<void> {
  await mkdir(path.dirname(file), { recursive: true });
  const tmp = `${file}.tmp`;
  await writeFile(tmp, data);
  await rename(tmp, file);
}

export function labelerPlugin(fixturesDir: string): Plugin {
  const labelsDir = path.join(fixturesDir, 'labels');
  const peaksDir = path.join(fixturesDir, 'peaks');

  async function handle(req: IncomingMessage, res: ServerResponse, route: Route): Promise<void> {
    const send = (status: number, body: unknown): void => {
      res.statusCode = status;
      res.setHeader('content-type', 'application/json');
      res.end(JSON.stringify(body));
    };
    if (route.kind === 'clips') {
      if (req.method !== 'GET') throw new HttpError(405, 'Method not allowed');
      const files = await listClipFiles(fixturesDir);
      const labeled = new Set(await readdir(labelsDir).catch(() => [] as string[]));
      send(
        200,
        files.map(({ name, set }) => ({
          name,
          set,
          hasLabels: labeled.has(`${clipStem(name)}.json`),
        })),
      );
      return;
    }
    // The clip must exist: no files for clips that aren't there.
    const clips = await listClipFiles(fixturesDir);
    if (!clips.some((c) => c.name === route.clip)) throw new HttpError(404, 'No such clip');
    const stem = clipStem(route.clip);

    if (route.kind === 'labels' || route.kind === 'peaks') {
      const file = path.join(route.kind === 'labels' ? labelsDir : peaksDir, `${stem}.json`);
      if (req.method === 'GET') {
        const text = await readFile(file, 'utf8').catch(() => null);
        if (text === null)
          throw new HttpError(404, route.kind === 'labels' ? 'No labels yet' : 'No peaks yet');
        res.setHeader('content-type', 'application/json');
        res.end(text);
        return;
      }
      if (req.method === 'PUT') {
        const body = (await readBody(req, maxJsonBytes)).toString('utf8');
        try {
          JSON.parse(body);
        } catch {
          throw new HttpError(400, 'Not JSON');
        }
        await writeAtomic(file, body);
        send(200, { ok: true });
        return;
      }
      throw new HttpError(405, 'Method not allowed');
    }

    const image = path.join(labelsDir, stem, `${route.key}.jpg`);
    if (req.method === 'PUT') {
      const body = await readBody(req, maxImageBytes);
      if (body[0] !== 0xff || body[1] !== 0xd8) throw new HttpError(400, 'Not a JPEG');
      await writeAtomic(image, body);
      send(200, { ok: true });
      return;
    }
    if (req.method === 'DELETE') {
      await rm(image, { force: true });
      send(200, { ok: true });
      return;
    }
    throw new HttpError(405, 'Method not allowed');
  }

  return {
    name: 'juggle-labeler-api',
    apply: 'serve',
    configureServer(server) {
      // Clips are asked for by name (/fixtures-private/<name>); serve them from train/ or test/.
      server.middlewares.use((req, _res, next) => {
        const [urlPath = '', query] = (req.url ?? '').split('?');
        const name = flatClipName(urlPath);
        if (name === null) {
          next();
          return;
        }
        listClipFiles(fixturesDir).then(
          (files) => {
            const hit = files.find((f) => f.name === name);
            if (hit !== undefined && hit.set !== 'unsorted') {
              req.url = `/fixtures-private/${hit.set}/${encodeURIComponent(name)}${query === undefined ? '' : `?${query}`}`;
            }
            next();
          },
          () => {
            next();
          },
        );
      });
      // The folder is outside web/, so Vite does not serve it by itself. Also the models of ?trialmodels.
      server.middlewares.use(serveFolder(fixturesDir, '/fixtures-private/'));
      server.middlewares.use((req, res, next) => {
        const url = req.url ?? '';
        if (!url.startsWith(apiPrefix)) {
          next();
          return;
        }
        const fail = (status: number, message: string): void => {
          res.statusCode = status;
          res.setHeader('content-type', 'application/json');
          res.end(JSON.stringify({ error: message }));
        };
        if (!isAllowedRequest({ headers: req.headers, remoteAddress: req.socket.remoteAddress })) {
          fail(403, 'Forbidden');
          return;
        }
        const route = parseRoute(url.slice(apiPrefix.length).split('?')[0] ?? '');
        if (route === null) {
          fail(404, 'Unknown route');
          return;
        }
        handle(req, res, route).catch((err: unknown) => {
          if (err instanceof HttpError) fail(err.status, err.message);
          else {
            server.config.logger.error(`labeler API: ${String(err)}`);
            fail(500, 'Server error');
          }
        });
      });
    },
  };
}
