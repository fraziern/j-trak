import { IDBFactory } from 'fake-indexeddb';
import { describe, expect, it } from 'vitest';
import { maxRecords } from '../game/history';
import { sampleDetail, sampleRecord } from '../game/testRounds';
import { RoundStore, requestPersistence, storageStatus } from './roundStore';

const open = async (): Promise<RoundStore> => {
  const store = await RoundStore.open(new IDBFactory());
  if (store === null) throw new Error('no store');
  return store;
};

describe('RoundStore', () => {
  it('is null without IndexedDB', async () => {
    expect(await RoundStore.open(undefined)).toBeNull();
  });

  it('keeps records oldest first, and says which have a detail', async () => {
    const store = await open();
    await store.put({ record: sampleRecord(30), detail: null });
    await store.put({ record: sampleRecord(10), detail: sampleDetail() });
    const { records, withDetail } = await store.loadAll();
    expect(records.map((r) => r.endedAtMs)).toEqual([10, 30]);
    expect([...withDetail]).toEqual([10]);
  });

  it('gives a round’s detail back, or null for one without', async () => {
    const store = await open();
    await store.put({ record: sampleRecord(1), detail: sampleDetail() });
    await store.put({ record: sampleRecord(2), detail: null });
    expect(await store.getDetail(1)).toEqual(sampleDetail());
    expect(await store.getDetail(2)).toBeNull();
    expect(await store.getDetail(99)).toBeNull();
  });

  it('removes one round with its detail', async () => {
    const store = await open();
    await store.put({ record: sampleRecord(1), detail: sampleDetail() });
    await store.put({ record: sampleRecord(2), detail: sampleDetail() });
    await store.remove(1);
    const { records, withDetail } = await store.loadAll();
    expect(records.map((r) => r.endedAtMs)).toEqual([2]);
    expect([...withDetail]).toEqual([2]);
  });

  it('replaces a round saved again with the same end time', async () => {
    const store = await open();
    await store.put({ record: sampleRecord(1), detail: sampleDetail() });
    await store.put({ record: { ...sampleRecord(1), points: 99 }, detail: null });
    const { records, withDetail } = await store.loadAll();
    expect(records).toHaveLength(1);
    expect(records[0]?.points).toBe(99);
    expect(withDetail.size).toBe(0);
  });

  it('saves a changed record without touching its detail', async () => {
    const store = await open();
    await store.put({ record: sampleRecord(1), detail: sampleDetail() });
    await store.putRecord({ ...sampleRecord(1), pattern: '552' });
    expect((await store.loadAll()).records[0]?.pattern).toBe('552');
    expect(await store.getDetail(1)).toEqual(sampleDetail());
  });

  it('drops the oldest rounds and their details past the limit', async () => {
    const store = await open();
    for (let i = 1; i <= maxRecords + 2; i++) {
      await store.put({ record: sampleRecord(i), detail: i <= 2 ? sampleDetail() : null });
    }
    const { records, withDetail } = await store.loadAll();
    expect(records).toHaveLength(maxRecords);
    expect(records[0]?.endedAtMs).toBe(3);
    expect(withDetail.size).toBe(0);
  }, 60_000);

  it('exports everything and clears', async () => {
    const store = await open();
    await store.put({ record: sampleRecord(1), detail: sampleDetail() });
    await store.put({ record: sampleRecord(2), detail: null });
    const all = await store.exportAll();
    expect(all.map((r) => r.detail !== null)).toEqual([true, false]);
    await store.clear();
    expect((await store.loadAll()).records).toEqual([]);
  });
});

describe('persistence', () => {
  const manager = (persisted: boolean, grants: boolean): StorageManager =>
    ({
      persisted: () => Promise.resolve(persisted),
      persist: () => Promise.resolve(grants),
      estimate: () => Promise.resolve({ usage: 2_097_152 }),
    }) as unknown as StorageManager;

  it('asks once, and reports what the browser says', async () => {
    expect(await requestPersistence(manager(true, false))).toBe(true);
    expect(await requestPersistence(manager(false, true))).toBe(true);
    expect(await requestPersistence(manager(false, false))).toBe(false);
    expect(await requestPersistence(undefined)).toBe(false);
  });

  it('describes the storage in a line', async () => {
    expect(await storageStatus(manager(true, true))).toContain('kept by the browser');
    expect(await storageStatus(manager(false, false))).toContain('Use Export');
    expect(await storageStatus(manager(false, false))).toContain('2.0 MB');
    expect(await storageStatus(undefined)).toBe('');
  });
});
