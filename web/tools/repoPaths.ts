/** Folders of the repo that are outside web/, and paths typed on the command line. */
import { existsSync } from 'node:fs';
import path from 'node:path';

export const repoRoot = path.resolve(import.meta.dirname, '..', '..');
/** Recorded clips, labels, logs and evaluations (gitignored, SPEC D12). */
export const fixturesDir = path.join(repoRoot, 'fixtures-private');
/** Models, sounds and golden data that the Android app uses too. */
export const sharedDir = path.join(repoRoot, 'shared');

/**
 * A file or folder named on the command line. npm runs the tools in web/, but the docs and the
 * tools' own output name files from the repo root (`fixtures-private/logs/x.json`), so a relative
 * path that is not in the current folder is taken from there.
 */
export function argPath(arg: string, cwd = process.cwd()): string {
  const here = path.resolve(cwd, arg);
  if (path.isAbsolute(arg) || existsSync(here)) return here;
  const fromRoot = path.resolve(repoRoot, arg);
  const isPrivate = path.normalize(arg).split(path.sep)[0] === 'fixtures-private';
  return isPrivate || existsSync(fromRoot) ? fromRoot : here;
}
