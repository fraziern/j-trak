/** Helpers for classes that take an options object: defaults, and range checks by name. */

/** `value` if it is finite and positive (or zero, with `allowZero`); else a RangeError naming it. */
export function requireNumber(name: string, value: number, allowZero = false): number {
  if (!Number.isFinite(value) || value < 0 || (!allowZero && value === 0)) {
    throw new RangeError(
      `${name} must be ${allowZero ? 'non-negative' : 'positive'}: ${String(value)}`,
    );
  }
  return value;
}

/** `requireNumber` for each of the named options. */
export function requireNumbers<K extends string>(
  options: Readonly<Record<K, number>>,
  names: readonly K[],
  allowZero = false,
): void {
  for (const name of names) requireNumber(name, options[name], allowZero);
}

/**
 * The defaults with the given options on top. An option that is undefined or null (from JSON)
 * keeps its default; options that have no default here are left out.
 */
export function withDefaults<D extends object>(defaults: D, options: Partial<D>): D {
  const result = { ...defaults };
  for (const key of Object.keys(defaults) as (keyof D)[]) {
    result[key] = options[key] ?? defaults[key];
  }
  return result;
}
