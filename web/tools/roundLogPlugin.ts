/**
 * Dev-server API that stores the track log of a finished round (`?autolog` in the app) in
 * fixtures-private/logs/, so rounds can be run and scored without pressing Save track log. Runs
 * only under `vite` (dev), never in a build; same loopback and same-origin rules as the labeler
 * API. Nothing leaves the PC.
 */
import path from 'node:path';
import type { Plugin } from 'vite';
import { HttpError, isAllowedRequest, readBody, writeAtomic } from './labelerPlugin.ts';

export const roundLogPrefix = '/__rounds/api/log/';
const maxLogBytes = 200 * 1024 * 1024;

/** A log file name we accept: no paths, `.json`. */
export function isLogName(name: string): boolean {
  return /^[\w][\w.-]*\.json$/.test(name) && !name.includes('..');
}

export function roundLogPlugin(fixturesDir: string): Plugin {
  const logsDir = path.join(fixturesDir, 'logs');
  return {
    name: 'juggle-round-log-api',
    apply: 'serve',
    configureServer(server) {
      server.middlewares.use((req, res, next) => {
        const url = req.url ?? '';
        if (!url.startsWith(roundLogPrefix)) {
          next();
          return;
        }
        const reply = (status: number, body: unknown): void => {
          res.statusCode = status;
          res.setHeader('content-type', 'application/json');
          res.end(JSON.stringify(body));
        };
        if (!isAllowedRequest({ headers: req.headers, remoteAddress: req.socket.remoteAddress })) {
          reply(403, { error: 'Forbidden' });
          return;
        }
        let name = '';
        try {
          name = decodeURIComponent(url.slice(roundLogPrefix.length).split('?')[0] ?? '');
        } catch {
          // left empty: rejected below
        }
        void (async () => {
          if (!isLogName(name)) throw new HttpError(404, 'Bad log name');
          if (req.method !== 'PUT') throw new HttpError(405, 'Method not allowed');
          const body = (await readBody(req, maxLogBytes)).toString('utf8');
          try {
            JSON.parse(body);
          } catch {
            throw new HttpError(400, 'Not JSON');
          }
          await writeAtomic(path.join(logsDir, name), body);
          reply(200, { ok: true, file: `logs/${name}` });
        })().catch((err: unknown) => {
          if (err instanceof HttpError) reply(err.status, { error: err.message });
          else {
            server.config.logger.error(`round log API: ${String(err)}`);
            reply(500, { error: 'Server error' });
          }
        });
      });
    },
  };
}
