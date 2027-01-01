/** Whether a parsed JSON value is a plain object, so its fields can be checked one by one. */
export const isRecord = (v: unknown): v is Record<string, unknown> =>
  typeof v === 'object' && v !== null && !Array.isArray(v);
