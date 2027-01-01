import { describe, expect, it } from 'vitest';
import { describeLogDetector } from './logInfo';

describe('describeLogDetector', () => {
  it('says when the log does not record the detector', () => {
    expect(describeLogDetector({})).toContain('not recorded');
  });
  it('names the model, whether it is a trial, the backend and the app', () => {
    const text = describeLogDetector({
      app: 'abc123',
      detector: {
        model: 'ball-320',
        selected: 'ball-416',
        inputSizePx: 320,
        backend: 'wasm',
        gpu: null,
        trial: true,
        fallbackReason: null,
      },
    });
    expect(text).toBe(
      'detector: ball-320 (for ball-416) TRIAL (fixtures-private/models), wasm, app abc123',
    );
  });
});
