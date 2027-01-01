import { describe, expect, it } from 'vitest';
import { mkdtemp, mkdir, writeFile } from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import {
  clipStem,
  flatClipName,
  isAllowedRequest,
  isClipName,
  listClipFiles,
  parseRoute,
} from './labelerPlugin';

describe('labelerPlugin request checks', () => {
  it('accepts plain clip names only', () => {
    expect(isClipName('20261130_A1_lights-on_01.mp4')).toBe(true);
    expect(isClipName('clip.MOV')).toBe(true);
    expect(isClipName('2026-12-20 13-36-11.mp4')).toBe(true);
    for (const bad of [
      '../secret.mp4',
      'a/b.mp4',
      'a\\b.mp4',
      '.hidden.mp4',
      ' leading.mp4',
      'x.txt',
      'a..mp4',
      'clip.webm',
    ]) {
      expect(isClipName(bad), bad).toBe(false);
    }
  });

  it('parses routes and rejects traversal, even URL-encoded', () => {
    expect(parseRoute('clips')).toEqual({ kind: 'clips' });
    expect(parseRoute('labels/a.mp4')).toEqual({ kind: 'labels', clip: 'a.mp4' });
    expect(parseRoute('frame/a.mp4/0001234568')).toEqual({
      kind: 'frame',
      clip: 'a.mp4',
      key: '0001234568',
    });
    expect(parseRoute('peaks/a.mp4')).toEqual({ kind: 'peaks', clip: 'a.mp4' });
    expect(parseRoute('peaks/a%20b.mp4')).toEqual({ kind: 'peaks', clip: 'a b.mp4' });
    expect(parseRoute('peaks/..%2Fa.mp4')).toBeNull();
    expect(parseRoute('peaks/a.mp4/extra')).toBeNull();
    expect(parseRoute('peaks/a.txt')).toBeNull();
    expect(parseRoute('labels/..%2Fa.mp4')).toBeNull();
    expect(parseRoute('labels/a%5Cb.mp4')).toBeNull();
    expect(parseRoute('frame/a.mp4/..')).toBeNull();
    expect(parseRoute('frame/a.mp4/123')).toBeNull();
    expect(parseRoute('labels/%E0%A4%A')).toBeNull(); // malformed escape
    expect(parseRoute('labels/a.mp4/extra')).toBeNull();
  });

  it('only allows same-origin requests from loopback with the labeler header', () => {
    const ok = { 'sec-fetch-site': 'same-origin', 'x-labeler': '1' };
    expect(isAllowedRequest({ headers: ok, remoteAddress: '127.0.0.1' })).toBe(true);
    expect(isAllowedRequest({ headers: ok, remoteAddress: '::1' })).toBe(true);
    expect(isAllowedRequest({ headers: ok, remoteAddress: '::ffff:127.0.0.1' })).toBe(true);
    expect(isAllowedRequest({ headers: ok, remoteAddress: '192.168.1.5' })).toBe(false);
    expect(
      isAllowedRequest({
        headers: { ...ok, 'sec-fetch-site': 'cross-site' },
        remoteAddress: '127.0.0.1',
      }),
    ).toBe(false);
    expect(
      isAllowedRequest({ headers: { 'sec-fetch-site': 'same-origin' }, remoteAddress: '::1' }),
    ).toBe(false);
  });

  it('clipStem drops the extension', () => {
    expect(clipStem('20261130_A1_lights-on_01.mp4')).toBe('20261130_A1_lights-on_01');
  });
});

describe('clip folders', () => {
  it('lists train/, test/ and loose clips with their set', async () => {
    const dir = await mkdtemp(path.join(os.tmpdir(), 'clips-'));
    await mkdir(path.join(dir, 'train'));
    await mkdir(path.join(dir, 'test'));
    await writeFile(path.join(dir, 'train', 'b.mp4'), '');
    await writeFile(path.join(dir, 'test', 'a.mp4'), '');
    await writeFile(path.join(dir, 'c.mp4'), '');
    await writeFile(path.join(dir, 'notes.txt'), '');
    const files = await listClipFiles(dir);
    expect(files.map((f) => [f.name, f.set])).toEqual([
      ['a.mp4', 'test'],
      ['b.mp4', 'train'],
      ['c.mp4', 'unsorted'],
    ]);
  });

  it('flatClipName takes /fixtures-private/<clip> only', () => {
    expect(flatClipName('/fixtures-private/a%2Db.mp4')).toBe('a-b.mp4');
    expect(flatClipName('/fixtures-private/a%20b.mp4')).toBe('a b.mp4');
    expect(flatClipName('/fixtures-private/test/a.mp4')).toBeNull();
    expect(flatClipName('/fixtures-private/models/ball-416.onnx')).toBeNull();
    expect(flatClipName('/fixtures-private/..%2Fa.mp4')).toBeNull();
  });
});
