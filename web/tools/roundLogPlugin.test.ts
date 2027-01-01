import { describe, expect, it } from 'vitest';
import { isLogName } from './roundLogPlugin';

describe('isLogName', () => {
  it('accepts the names the app writes', () => {
    expect(isLogName('track-log-20261201_G3_lights-on_01-35.4s.json')).toBe(true);
  });
  it('refuses paths, traversal and other extensions', () => {
    expect(isLogName('../x.json')).toBe(false);
    expect(isLogName('a/b.json')).toBe(false);
    expect(isLogName('a\b.json')).toBe(false);
    expect(isLogName('a..b.json')).toBe(false);
    expect(isLogName('x.mp4')).toBe(false);
    expect(isLogName('.json')).toBe(false);
  });
});
