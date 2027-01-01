import type { TrackLogMeta } from '../src/track/trackLog.ts';

/** One line saying what produced a track log's detections (older logs do not say). */
export function describeLogDetector(meta: Partial<TrackLogMeta>): string {
  const d = meta.detector;
  const app = meta.app === undefined ? '' : `, app ${meta.app}`;
  if (d === undefined) return `detector: not recorded (log from an older build)${app}`;
  const model = d.model === d.selected ? d.model : `${d.model} (for ${d.selected})`;
  const gpu = d.gpu === null ? '' : ` on ${d.gpu}`;
  const fallback = d.fallbackReason === null ? '' : ', fell back from WebGPU';
  return `detector: ${model}${d.trial ? ' TRIAL (fixtures-private/models)' : ' published'}, ${d.backend}${gpu}${fallback}${app}`;
}
