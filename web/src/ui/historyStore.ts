import { parseHistory, serializeHistory, type RoundRecord } from '../game/history';

export const historyKey = 'juggle-targets.history';

/** The saved rounds, oldest first; storage that is missing or refuses to read is not an error. */
export function loadHistory(
  storage: Pick<Storage, 'getItem'> | null = safeStorage(),
): RoundRecord[] {
  try {
    return parseHistory(storage?.getItem(historyKey) ?? null);
  } catch {
    return [];
  }
}

/** Writes the rounds; a full or blocked storage (private mode) is ignored. */
export function saveHistory(
  records: readonly RoundRecord[],
  storage: Pick<Storage, 'setItem'> | null = safeStorage(),
): void {
  try {
    storage?.setItem(historyKey, serializeHistory(records));
  } catch {
    // Not saving only means this round is missing from the history after a reload.
  }
}

function safeStorage(): Storage | null {
  try {
    return globalThis.localStorage;
  } catch {
    return null; // access itself can throw when storage is blocked
  }
}

/** Removes the old `localStorage` copy of the history, once the rounds are in IndexedDB (SPEC 8.3). */
export function clearLegacyHistory(
  storage: Pick<Storage, 'removeItem'> | null = safeStorage(),
): void {
  try {
    storage?.removeItem(historyKey);
  } catch {
    // Left in place: the next start finds the rounds already stored and removes it then.
  }
}
