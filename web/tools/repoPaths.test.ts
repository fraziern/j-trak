import path from 'node:path';
import { describe, expect, it } from 'vitest';
import { argPath, fixturesDir, repoRoot } from './repoPaths';

const web = path.join(repoRoot, 'web');

describe('argPath', () => {
  it('finds a file in the current folder first', () => {
    expect(argPath('package.json', web)).toBe(path.join(web, 'package.json'));
  });
  it('takes a path named from the repo root', () => {
    expect(argPath('shared/ballClasses.json', web)).toBe(
      path.join(repoRoot, 'shared', 'ballClasses.json'),
    );
    // Also for a file to be written, which does not exist yet.
    expect(argPath('fixtures-private/logs/new.json', web)).toBe(
      path.join(fixturesDir, 'logs', 'new.json'),
    );
  });
  it('leaves absolute paths and unknown files alone', () => {
    const abs = path.join(repoRoot, 'nope.json');
    expect(argPath(abs, web)).toBe(abs);
    expect(argPath('nope.json', web)).toBe(path.join(web, 'nope.json'));
  });
});
