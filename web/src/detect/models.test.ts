import { describe, expect, it } from 'vitest';
import {
  ballClassIds,
  ballColorOf,
  defaultModelId,
  detectorModels,
  findModel,
  isBallClass,
  modelForBackend,
  modelUrl,
  trialModels,
} from './models';

const coco = { id: 'yolo26n-320', inputSizePx: 320, classes: 'coco' } as const;
const ball = {
  id: 'ball-416',
  inputSizePx: 416,
  classes: 'ballColors',
  wasmModelId: 'ball-320',
} as const;

describe('models', () => {
  it('starts on ball-416, or the pretrained yolo26n-320 without the ball models', () => {
    expect(defaultModelId(detectorModels)).toBe('ball-416');
    expect(defaultModelId(detectorModels.filter((m) => m.classes === 'coco'))).toBe('yolo26n-320');
  });

  it('runs the WASM variant of the ball model on WASM only', () => {
    const models = detectorModels;
    expect(modelForBackend(ball, 'wasm', models).id).toBe('ball-320');
    expect(modelForBackend(ball, 'webgpu', models).id).toBe('ball-416');
    expect(modelForBackend(coco, 'wasm', models)).toBe(coco);
    expect(modelForBackend(ball, 'wasm', [ball]).id).toBe('ball-416'); // variant not offered
  });

  it('lists the ball and the pretrained models with their input sizes', () => {
    expect(detectorModels.map((m) => `${m.id}:${String(m.inputSizePx)}`)).toEqual([
      'ball-416:416',
      'ball-320:320',
      'ball-outdoor-416:416',
      'ball-outdoor-320:320',
      'yolo26n-320:320',
      'yolo26n-416:416',
      'yolo11n-320:320',
      'yolo11n-416:416',
    ]);
  });

  it('finds a model by id, including the ball models', () => {
    expect(findModel('ball-416')).toEqual(ball);
    expect(findModel('nope')).toBeUndefined();
  });

  it('builds URLs under the Vite base path, with or without a trailing slash', () => {
    expect(modelUrl('/', coco)).toBe('/models/yolo26n-320.onnx');
    expect(modelUrl('/juggle/', coco)).toBe('/juggle/models/yolo26n-320.onnx');
    expect(modelUrl('/juggle', coco)).toBe('/juggle/models/yolo26n-320.onnx');
    expect(modelUrl('/', ball)).toBe('/models/ball-416.onnx');
  });

  it('knows which class ids are balls, and their colors', () => {
    expect(ballClassIds(coco)).toEqual([32]);
    expect(ballClassIds(ball)).toBeNull();
    expect(isBallClass(coco, 32)).toBe(true);
    expect(isBallClass(coco, 0)).toBe(false);
    // every class of the shared list is a ball (SPEC 7.3); an id past the list is not
    expect([0, 1, 2, 3, 4, 5, 6, 7].map((id) => isBallClass(ball, id))).toEqual([
      true,
      true,
      true,
      true,
      true,
      true,
      true,
      false,
    ]);
    expect([0, 1, 2, 3, 4, 5, 6, 7].map((id) => ballColorOf(ball, id))).toEqual([
      'red',
      'green',
      'blue',
      'unknown',
      'purple',
      'white',
      'lightblue',
      null,
    ]);
    expect(ballColorOf(coco, 32)).toBeNull();
  });
});

describe('the outdoor models', () => {
  it('are offered but are not the default, and run their own 320 on WASM', () => {
    expect(defaultModelId()).toBe('ball-416');
    const outdoor = findModel('ball-outdoor-416');
    expect(outdoor?.classes).toBe('ballColors');
    if (outdoor === undefined) return;
    expect(modelForBackend(outdoor, 'wasm', detectorModels).id).toBe('ball-outdoor-320');
    expect(modelUrl('/', outdoor)).toBe('/models/ball-outdoor-416.onnx');
  });
});

describe('trialModels', () => {
  it('loads only the ball models from fixtures-private/models/', () => {
    const urls = trialModels(detectorModels).map((m) => modelUrl('/', m));
    expect(urls).toContain('/fixtures-private/models/ball-416.onnx');
    expect(urls).toContain('/fixtures-private/models/ball-320.onnx');
    expect(urls).toContain('/models/yolo26n-416.onnx');
  });
});
