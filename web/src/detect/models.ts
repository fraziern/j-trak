import { ballColorNames } from './ballClasses';
import { cocoClass } from './types';

export { ballColorNames };

/**
 * What a model's class ids mean: COCO (pretrained, balls are class 32 'sports ball') or our
 * fine-tuned ball colors (training/build_dataset.py order, every class is a ball).
 */
export type ModelClasses = 'coco' | 'ballColors';

export interface DetectorModel {
  id: string;
  inputSizePx: number;
  classes: ModelClasses;
  /**
   * The model to run instead on WASM (chosen or fallen back to): same classes, smaller input.
   * On WebGPU the input size barely changes the time, on WASM 320 is ~1.7x faster (SPEC 1.4).
   */
  wasmModelId?: string;
  /** Folder of the .onnx file under the base URL; 'models' (shared/models/) if unset. */
  dir?: string;
}

/**
 * The models the app offers, all served from shared/models/: the fine-tuned ball-color models
 * (training/train.py, SPEC 4.3; the weights are published, the footage is not, SPEC D12, 4.4) and
 * the pretrained ones exported by training/export.py (training/README.md).
 */
export const detectorModels: readonly DetectorModel[] = [
  { id: 'ball-416', inputSizePx: 416, classes: 'ballColors', wasmModelId: 'ball-320' },
  { id: 'ball-320', inputSizePx: 320, classes: 'ballColors' },
  // The alternative for dull outdoor light (SPEC D14): never the default, since indoor use comes first.
  {
    id: 'ball-outdoor-416',
    inputSizePx: 416,
    classes: 'ballColors',
    wasmModelId: 'ball-outdoor-320',
  },
  { id: 'ball-outdoor-320', inputSizePx: 320, classes: 'ballColors' },
  { id: 'yolo26n-320', inputSizePx: 320, classes: 'coco' },
  { id: 'yolo26n-416', inputSizePx: 416, classes: 'coco' },
  { id: 'yolo11n-320', inputSizePx: 320, classes: 'coco' },
  { id: 'yolo11n-416', inputSizePx: 416, classes: 'coco' },
];

/**
 * The same models with the fine-tuned ones loaded from fixtures-private/models/, where
 * training/train.py writes its latest, to try a retrain before shipping it. Only the dev server
 * serves that folder.
 */
export function trialModels(models: readonly DetectorModel[]): DetectorModel[] {
  return models.map((m) =>
    m.classes === 'ballColors' ? { ...m, dir: 'fixtures-private/models' } : m,
  );
}

/**
 * The menu's starting model (SPEC 1.4, decided 2026-12-01): ball-416, which runs ball-320 on
 * WASM; else the pretrained NMS-free model at the cheaper input size. Keep `precacheModels` in
 * vite.config.ts equal to this (the service worker caches it on install, SPEC 5.7).
 */
export function defaultModelId(models: readonly DetectorModel[] = detectorModels): string {
  const preferred = findModel('ball-416', models) ?? findModel('yolo26n-320', models);
  return preferred?.id ?? models[0]?.id ?? '';
}

/** The model to run on this backend: its WASM variant on WASM, if it has one offered. */
export function modelForBackend(
  model: DetectorModel,
  backend: 'webgpu' | 'wasm',
  models: readonly DetectorModel[],
): DetectorModel {
  if (backend !== 'wasm' || model.wasmModelId === undefined) return model;
  return findModel(model.wasmModelId, models) ?? model;
}

export function findModel(
  id: string,
  models: readonly DetectorModel[] = detectorModels,
): DetectorModel | undefined {
  return models.find((m) => m.id === id);
}

/** Same-origin URL, honoring Vite's base path so subpath deployments work. */
export function modelUrl(baseUrl: string, model: DetectorModel): string {
  const base = baseUrl.endsWith('/') ? baseUrl : `${baseUrl}/`;
  return `${base}${model.dir ?? 'models'}/${model.id}.onnx`;
}

/** Class ids to keep for "balls only": COCO sports ball, or every class of a ball model. */
export function ballClassIds(model: DetectorModel): readonly number[] | null {
  return model.classes === 'coco' ? [cocoClass.sportsBall] : null;
}

export function isBallClass(model: DetectorModel, classId: number): boolean {
  return model.classes === 'coco'
    ? classId === cocoClass.sportsBall
    : classId < ballColorNames.length;
}

/** The ball color a ball model names, or null (COCO models, unknown ids). */
export function ballColorOf(model: DetectorModel, classId: number): string | null {
  return model.classes === 'ballColors' ? (ballColorNames[classId] ?? null) : null;
}
