/**
 * Lets the dev server serve a folder that is outside the web app's own (shared/, fixtures-private/)
 * under a URL of ours. Vite still sends the file, so types and range requests (seeking in a
 * clip) work as for any other file; the folder must be in `server.fs.allow`.
 */
import { stat } from 'node:fs/promises';
import path from 'node:path';
import type { Connect } from 'vite';

/** The file a URL path names under `dir`, for URLs that start with `prefix`; null if it names none or leaves `dir`. */
export function fileUnder(dir: string, prefix: string, urlPath: string): string | null {
  if (!urlPath.startsWith(prefix)) return null;
  let rel: string;
  try {
    rel = decodeURIComponent(urlPath.slice(prefix.length));
  } catch {
    return null;
  }
  const unsafe = /[\\:\0]/.test(rel);
  const parts = rel.split('/');
  if (unsafe || parts.some((p) => p === '' || p === '.' || p === '..')) return null;
  return path.join(dir, ...parts);
}

/** Vite's own URL for a file anywhere on disk. */
export function viteFileUrl(file: string): string {
  const parts = file.replaceAll('\\', '/').replace(/^\//, '').split('/');
  // The drive letter's colon must stay as it is.
  return `/@fs/${parts.map((p) => encodeURIComponent(p).replaceAll('%3A', ':')).join('/')}`;
}

/** Points requests for existing files at Vite's URL for them; everything else passes unchanged. */
export function serveFolder(dir: string, prefix: string): Connect.NextHandleFunction {
  return (req, _res, next) => {
    const [urlPath = '', query] = (req.url ?? '').split('?');
    const file = fileUnder(dir, prefix, urlPath);
    if (file === null) {
      next();
      return;
    }
    stat(file).then(
      (s) => {
        if (s.isFile()) req.url = viteFileUrl(file) + (query === undefined ? '' : `?${query}`);
        next();
      },
      () => {
        next();
      },
    );
  };
}
