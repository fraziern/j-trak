import { IDBFactory } from 'fake-indexeddb';
import { describe, expect, it, vi } from 'vitest';
import { maxRecords, serializeHistory, type RoundRecord } from '../game/history';
import { sampleDetail, sampleRecord } from '../game/testRounds';
import { historyKey, loadHistory } from './historyStore';
import { RoundHistory } from './roundHistory';
import { RoundStore } from './roundStore';

class MemoryStorage {
  private readonly items = new Map<string, string>();
  getItem(key: string): string | null {
    return this.items.get(key) ?? null;
  }
  setItem(key: string, value: string): void {
    this.items.set(key, value);
  }
  removeItem(key: string): void {
    this.items.delete(key);
  }
}

function setup({ database = true, legacy = [] as RoundRecord[] } = {}) {
  const storage = new MemoryStorage();
  if (legacy.length > 0) storage.setItem(historyKey, serializeHistory(legacy));
  const notify = vi.fn();
  const factory = database ? new IDBFactory() : undefined;
  const open = async (): Promise<RoundStore | null> =>
    factory === undefined ? null : RoundStore.open(factory);
  /** The app starting, again on the same device when called twice. */
  const start = (openStore = open): RoundHistory =>
    new RoundHistory({ notify, storage, openStore });
  return { storage, notify, open, start };
}

const ids = (history: RoundHistory): number[] => history.records.map((r) => r.endedAtMs);
const round = (id: number, detail = true) => ({
  record: sampleRecord(id),
  detail: detail ? sampleDetail() : null,
});

describe.each([true, false])('RoundHistory (database: %s)', (database) => {
  it('keeps added, edited and removed rounds for the next start', async () => {
    const { start, notify } = setup({ database });
    const first = start();
    await first.ready;
    for (const id of [1, 2, 3]) first.add(round(id));
    first.edit(sampleRecord(2), { balls: 4, pattern: '552' });
    first.remove(sampleRecord(1));
    expect(ids(first)).toEqual([2, 3]);
    await first.exportRounds(); // after the writes above
    const next = start();
    await next.ready;
    expect(ids(next)).toEqual([2, 3]);
    expect(next.records[0]).toMatchObject({ balls: 4, pattern: '552' });
    expect(next.hasDetail(sampleRecord(3))).toBe(database); // details need the database
    expect(notify).not.toHaveBeenCalled();
  });

  it('keeps a round that finishes while the history is loading', async () => {
    const { start } = setup({ database, legacy: [sampleRecord(1)] });
    const history = start();
    history.add(round(2));
    expect(ids(history)).toEqual([2]);
    await history.ready;
    expect(ids(history)).toEqual([1, 2]);
    await history.exportRounds();
    const next = start();
    await next.ready;
    expect(ids(next)).toEqual([1, 2]);
  });

  it('imports only rounds that are new, in order', async () => {
    const { start } = setup({ database });
    const history = start();
    await history.ready;
    history.add(round(5, false));
    const result = await history.importRounds([round(9), round(5), round(1)]);
    expect(result).toEqual({ added: 2, known: 1 });
    expect(ids(history)).toEqual([1, 5, 9]);
    expect(history.hasDetail(sampleRecord(5))).toBe(false); // the round here wins
  });

  it('leaves out imported rounds older than the limit allows', async () => {
    const { start } = setup({ database: false });
    const history = start();
    await history.importRounds(Array.from({ length: maxRecords }, (_, i) => round(100 + i, false)));
    expect(await history.importRounds([round(1), round(5000)])).toEqual({ added: 1, known: 0 });
    expect(history.records).toHaveLength(maxRecords);
    expect(ids(history)[0]).toBe(101);
    expect(history.hasDetail(sampleRecord(1))).toBe(false);
  });

  it('clears everything', async () => {
    const { start } = setup({ database, legacy: [sampleRecord(1)] });
    const history = start();
    await history.ready;
    history.clear();
    expect(history.records).toEqual([]);
    await history.exportRounds();
    const next = start();
    await next.ready;
    expect(next.records).toEqual([]);
  });
});

describe('RoundHistory import', () => {
  it('keeps a round that ends, and a deletion, while the rounds are being saved', async () => {
    const { start, open } = setup();
    const history = start(async () => {
      const store = await open();
      if (store === null) return null;
      const put = store.put.bind(store);
      let first = true;
      vi.spyOn(store, 'put').mockImplementation(async (r) => {
        if (r.record.endedAtMs === 2 && first) {
          first = false;
          history.add(round(5));
          history.remove(sampleRecord(1));
        }
        await put(r);
      });
      return store;
    });
    await history.ready;
    history.add(round(1));
    expect(await history.importRounds([round(2), round(3)])).toEqual({ added: 2, known: 0 });
    expect(ids(history)).toEqual([2, 3, 5]);
    const next = start();
    await next.ready;
    expect(ids(next)).toEqual([2, 3, 5]);
  });
});

describe('RoundHistory storage', () => {
  it('moves the rounds of an older version into the database', async () => {
    const { start, storage } = setup({ legacy: [sampleRecord(1), sampleRecord(2)] });
    const history = start();
    await history.ready;
    expect(ids(history)).toEqual([1, 2]);
    expect(storage.getItem(historyKey)).toBeNull();
  });

  it('gives a round’s detail back, or null', async () => {
    const { start } = setup();
    const history = start();
    await history.importRounds([round(1), round(2, false)]);
    expect(await history.getDetail(sampleRecord(1))).toEqual(sampleDetail());
    expect(await history.getDetail(sampleRecord(2))).toBeNull();
  });

  it('keeps the old rounds when the database fails to load', async () => {
    const { start, storage, open } = setup({ legacy: [sampleRecord(1)] });
    const history = start(async () => {
      const store = await open();
      if (store !== null) vi.spyOn(store, 'loadAll').mockRejectedValue(new Error('broken'));
      return store;
    });
    await history.ready;
    expect(ids(history)).toEqual([1]);
    expect(loadHistory(storage)).toHaveLength(1); // not moved, so not removed
  });

  it('says so when a write fails, and keeps the change on screen', async () => {
    const { start, notify, open } = setup();
    const history = start(async () => {
      const store = await open();
      if (store !== null) {
        for (const method of ['put', 'putRecord', 'remove', 'clear'] as const)
          vi.spyOn(store, method).mockRejectedValue(new Error('disk full'));
      }
      return store;
    });
    await history.ready;
    history.add(round(1));
    expect(ids(history)).toEqual([1]);
    await vi.waitFor(() => {
      expect(notify).toHaveBeenCalledWith('This round could not be saved on the device');
    });
    expect(history.hasDetail(sampleRecord(1))).toBe(false); // it cannot be opened again
    history.remove(sampleRecord(1));
    await vi.waitFor(() => {
      expect(notify).toHaveBeenCalledWith('The round could not be deleted from the device');
    });
  });
});
