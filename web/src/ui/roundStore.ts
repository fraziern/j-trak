/**
 * The rounds on the device (SPEC 8.3): IndexedDB, which holds far more than `localStorage`, does
 * not block the page, can keep a round's throws, arcs and still, and (once the page has asked for
 * persistent storage) is not cleared when the disk fills. Two stores keyed by the round's end time:
 * `rounds` (the record, always loaded) and `details` (loaded when a past dashboard is opened).
 */
import { maxRecords, parseRound, type RoundRecord } from '../game/history';
import { parseDetail, type RoundDetail, type StoredRound } from '../game/roundDetail';

/** The browser's database and storage manager, which a worker, a test or an old browser lacks. */
const browserDatabase = (): IDBFactory | undefined =>
  (globalThis as { indexedDB?: IDBFactory }).indexedDB;
const browserStorage = (): StorageManager | undefined =>
  (globalThis as { navigator?: { storage?: StorageManager } }).navigator?.storage;

const dbName = 'juggle-targets';
const dbVersion = 1;

function wrap<T>(request: IDBRequest<T>): Promise<T> {
  return new Promise((resolve, reject) => {
    request.onsuccess = () => {
      resolve(request.result);
    };
    request.onerror = () => {
      reject(request.error ?? new Error('IndexedDB request failed'));
    };
  });
}

function done(tx: IDBTransaction): Promise<void> {
  return new Promise((resolve, reject) => {
    tx.oncomplete = () => {
      resolve();
    };
    tx.onerror = () => {
      reject(tx.error ?? new Error('IndexedDB transaction failed'));
    };
    tx.onabort = () => {
      reject(tx.error ?? new Error('IndexedDB transaction aborted'));
    };
  });
}

export class RoundStore {
  private constructor(private readonly db: IDBDatabase) {}

  /** Opens (and on first use creates) the database; null when IndexedDB is missing or blocked. */
  static async open(
    factory: IDBFactory | undefined = browserDatabase(),
  ): Promise<RoundStore | null> {
    if (factory === undefined) return null;
    try {
      const request = factory.open(dbName, dbVersion);
      request.onupgradeneeded = () => {
        const db = request.result;
        db.createObjectStore('rounds', { keyPath: 'endedAtMs' });
        db.createObjectStore('details', { keyPath: 'endedAtMs' });
      };
      return new RoundStore(await wrap(request));
    } catch {
      return null; // private mode or a blocked database: the caller keeps using localStorage
    }
  }

  /** Every saved record, oldest first, and which of them still have a detail. */
  async loadAll(): Promise<{ records: RoundRecord[]; withDetail: Set<number> }> {
    const tx = this.db.transaction(['rounds', 'details'], 'readonly');
    const [rows, detailKeys] = await Promise.all([
      wrap(tx.objectStore('rounds').getAll() as IDBRequest<unknown[]>),
      wrap(tx.objectStore('details').getAllKeys()),
    ]);
    const records = rows
      .map(parseRound)
      .filter((r): r is RoundRecord => r !== null)
      .sort((a, b) => a.endedAtMs - b.endedAtMs);
    const withDetail = new Set(detailKeys.filter((k): k is number => typeof k === 'number'));
    return { records, withDetail };
  }

  /** Saves a round (replacing one with the same end time) and drops the oldest past the limit. */
  async put(round: StoredRound): Promise<void> {
    const tx = this.db.transaction(['rounds', 'details'], 'readwrite');
    const rounds = tx.objectStore('rounds');
    const details = tx.objectStore('details');
    rounds.put(round.record);
    if (round.detail !== null) details.put({ endedAtMs: round.record.endedAtMs, ...round.detail });
    else details.delete(round.record.endedAtMs);
    const keys = await wrap(rounds.getAllKeys());
    const extra = keys.length - maxRecords;
    if (extra > 0) {
      const oldest = keys.filter((k): k is number => typeof k === 'number').sort((a, b) => a - b);
      for (const key of oldest.slice(0, extra)) {
        rounds.delete(key);
        details.delete(key);
      }
    }
    await done(tx);
  }

  /** Saves a changed record, leaving the round's detail as it is. */
  async putRecord(record: RoundRecord): Promise<void> {
    const tx = this.db.transaction('rounds', 'readwrite');
    tx.objectStore('rounds').put(record);
    await done(tx);
  }

  /** The detail of a round, or null when it was not kept or does not read. */
  async getDetail(endedAtMs: number): Promise<RoundDetail | null> {
    const tx = this.db.transaction('details', 'readonly');
    const row: unknown = await wrap(tx.objectStore('details').get(endedAtMs));
    if (typeof row !== 'object' || row === null) return null;
    const copy: Record<string, unknown> = { ...row };
    delete copy.endedAtMs; // the key, not part of the detail
    return parseDetail(copy);
  }

  /** Every round with its detail, oldest first, for the export file. */
  async exportAll(): Promise<StoredRound[]> {
    const { records, withDetail } = await this.loadAll();
    const out: StoredRound[] = [];
    for (const record of records) {
      out.push({
        record,
        detail: withDetail.has(record.endedAtMs) ? await this.getDetail(record.endedAtMs) : null,
      });
    }
    return out;
  }

  /** Deletes one round and its detail. */
  async remove(endedAtMs: number): Promise<void> {
    const tx = this.db.transaction(['rounds', 'details'], 'readwrite');
    tx.objectStore('rounds').delete(endedAtMs);
    tx.objectStore('details').delete(endedAtMs);
    await done(tx);
  }

  async clear(): Promise<void> {
    const tx = this.db.transaction(['rounds', 'details'], 'readwrite');
    tx.objectStore('rounds').clear();
    tx.objectStore('details').clear();
    await done(tx);
  }
}

/**
 * Asks the browser to keep this site's storage when space runs low. Best effort: a browser may
 * refuse, and it is not asked twice once granted. Returns whether storage is persistent.
 */
export async function requestPersistence(
  storage: StorageManager | undefined = browserStorage(),
): Promise<boolean> {
  try {
    if (storage === undefined) return false;
    if (await storage.persisted()) return true;
    return await storage.persist();
  } catch {
    return false;
  }
}

/** One line for the history dialog: whether storage is kept, and how much the app uses. */
export async function storageStatus(
  storage: StorageManager | undefined = browserStorage(),
): Promise<string> {
  try {
    if (storage === undefined) return '';
    const persistent = await storage.persisted();
    const { usage } = await storage.estimate();
    const used = usage === undefined ? '' : ` Using ${(usage / 1_048_576).toFixed(1)} MB.`;
    return `${persistent ? 'Saved on this device and kept by the browser.' : 'Saved on this device, but the browser may delete it if space runs low. Use Export regularly to keep a backup.'}${used}`;
  } catch {
    return '';
  }
}
