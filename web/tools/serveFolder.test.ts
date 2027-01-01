import path from 'node:path';
import { describe, expect, it } from 'vitest';
import { fileUnder, viteFileUrl } from './serveFolder';

const dir = path.resolve('some', 'folder');

describe('fileUnder', () => {
  it('maps a URL under the prefix to a file in the folder', () => {
    expect(fileUnder(dir, '/models/', '/models/ball-416.onnx')).toBe(
      path.join(dir, 'ball-416.onnx'),
    );
    expect(fileUnder(dir, '/f/', '/f/test/a%20b.mp4')).toBe(path.join(dir, 'test', 'a b.mp4'));
  });

  it('refuses other URLs and paths that leave the folder, even URL-encoded', () => {
    for (const bad of [
      '/other/a.onnx',
      '/models/',
      '/models/../secret',
      '/models/..%2Fsecret',
      '/models/%2e%2e/secret',
      '/models/..%5Csecret',
      '/models//etc/passwd',
      '/models/C:/secret',
      '/models/a%00.onnx',
      '/models/%E0%A4%A',
    ]) {
      expect(fileUnder(dir, '/models/', bad), bad).toBeNull();
    }
  });
});

describe('viteFileUrl', () => {
  it('keeps the drive letter and encodes the rest', () => {
    expect(viteFileUrl('C:\\clips\\a b#1.mp4')).toBe('/@fs/C:/clips/a%20b%231.mp4');
    expect(viteFileUrl('/home/me/a.mp4')).toBe('/@fs/home/me/a.mp4');
  });
});
