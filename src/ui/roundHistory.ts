/**
 * The saved rounds (SPEC 5.6, 8.3): the list the app works with, and keeping it on the device. The
 * rounds live in IndexedDB (`RoundStore`), or in `localStorage` without their details where that is
 * not available. No DOM: the card that shows them is `historyDialog.ts`.
 *
 * Changes show in `records` at once and are written in the background; a failed write is reported
 * through `notify` and leaves the list as changed.
 */
import {
  addRecord,
  editRound,
  maxRecords,
  type RoundEdit,
  type RoundRecord,
} from '../game/history';
import type { RoundDetail, StoredRound } from '../game/roundDetail';
import { clearLegacyHistory, loadHistory, saveHistory } from './historyStore';
import { RoundStore, requestPersistence } from './roundStore';

export interface RoundHistoryOptions {
  /** Tells the player that something could not be saved. */
  notify: (message: string) => void;
  /** Opens the database; null when there is none. Default: the browser's. */
  openStore?: () => Promise<RoundStore | null>;
  /** Where the history is without a database, and where older versions kept it. Default: `localStorage`. */
  storage?: Pick<Storage, 'getItem' | 'setItem' | 'removeItem'>;
}

export class RoundHistory {
  /** The history is loaded. Rounds may be added before that. */
  readonly ready: Promise<void>;
  private records_: readonly RoundRecord[] = [];
  /** The rounds whose throws, arcs and still were kept, so their dashboards can be opened again. */
  private detailIds = new Set<number>();
  private store: RoundStore | null = null;
  private loaded = false;
  /** Rounds that finished while the history was loading. */
  private readonly early: StoredRound[] = [];
  private readonly notify: RoundHistoryOptions['notify'];
  private readonly storage: RoundHistoryOptions['storage'];

  constructor({ notify, storage, openStore = () => RoundStore.open() }: RoundHistoryOptions) {
    this.notify = notify;
    this.storage = storage;
    this.ready = this.load(openStore);
  }

  /** The saved rounds, oldest first. */
  get records(): readonly RoundRecord[] {
    return this.records_;
  }

  /** Whether the round's dashboard can be opened again. */
  hasDetail(record: RoundRecord): boolean {
    return this.detailIds.has(record.endedAtMs);
  }

  /** What the round's dashboard shows, or null when it was not kept or cannot be read. */
  async getDetail(record: RoundRecord): Promise<RoundDetail | null> {
    try {
      return (await this.store?.getDetail(record.endedAtMs)) ?? null;
    } catch {
      return null;
    }
  }

  /** Adds a finished round and saves it. */
  add(round: StoredRound): void {
    this.records_ = addRecord(this.records_, round.record);
    this.persist(round);
  }

  /** Deletes a round and its detail. */
  remove(record: RoundRecord): void {
    const id = record.endedAtMs;
    this.records_ = this.records_.filter((r) => r.endedAtMs !== id);
    this.detailIds.delete(id);
    this.write((store) => store.remove(id), 'The round could not be deleted from the device');
  }

  /** Changes a round's ball count and pattern. */
  edit(record: RoundRecord, change: RoundEdit): void {
    const edited = editRound(record, change);
    this.records_ = this.records_.map((r) => (r.endedAtMs === record.endedAtMs ? edited : r));
    this.write((store) => store.putRecord(edited), 'The change could not be saved on the device');
  }

  /** Deletes every round. */
  clear(): void {
    this.records_ = [];
    this.detailIds = new Set();
    this.write((store) => store.clear(), 'The saved rounds could not be deleted from the device');
    clearLegacyHistory(this.storage);
  }

  /** Every round with its detail, oldest first, for the export file. */
  async exportRounds(): Promise<StoredRound[]> {
    await this.ready;
    return this.store === null
      ? this.records_.map((record) => ({ record, detail: null }))
      : this.store.exportAll();
  }

  /**
   * Adds the rounds that are not here yet. Returns how many were added, and how many were already
   * here. The newest rounds up to the limit stay: older imports past it are not saved at all.
   */
  async importRounds(rounds: readonly StoredRound[]): Promise<{ added: number; known: number }> {
    await this.ready;
    const known = new Set(this.records_.map((r) => r.endedAtMs));
    const fresh = rounds.filter((r) => !known.has(r.record.endedAtMs));
    const listWith = (more: readonly StoredRound[]): RoundRecord[] =>
      [...this.records_, ...more.map((r) => r.record)]
        .sort((a, b) => a.endedAtMs - b.endedAtMs)
        .slice(-maxRecords);
    const fitting = new Set(listWith(fresh).map((r) => r.endedAtMs));
    const added = fresh.filter((r) => fitting.has(r.record.endedAtMs));
    if (this.store !== null) for (const round of added) await this.store.put(round);
    // The list as it is now: a round may have ended, or been deleted, while these were saved.
    this.records_ = listWith(added);
    const kept = new Set(this.records_.map((r) => r.endedAtMs));
    const withDetail = added.flatMap((r) => (r.detail === null ? [] : [r.record.endedAtMs]));
    this.detailIds = new Set([...this.detailIds, ...withDetail].filter((id) => kept.has(id)));
    if (this.store === null) saveHistory(this.records_, this.storage);
    return { added: added.length, known: rounds.length - fresh.length };
  }

  /**
   * Opens the store and loads the history. Rounds an older version kept in `localStorage` move into
   * it. Without IndexedDB the history stays in `localStorage` as before.
   */
  private async load(openStore: () => Promise<RoundStore | null>): Promise<void> {
    const legacy = loadHistory(this.storage);
    try {
      this.store = await openStore();
      if (this.store === null) {
        this.records_ = legacy;
      } else {
        if (legacy.length > 0) {
          const known = new Set((await this.store.loadAll()).records.map((r) => r.endedAtMs));
          for (const record of legacy) {
            if (!known.has(record.endedAtMs)) await this.store.put({ record, detail: null });
          }
          clearLegacyHistory(this.storage); // only once every round is in the new store
        }
        const all = await this.store.loadAll();
        this.records_ = all.records;
        this.detailIds = all.withDetail;
        void requestPersistence();
      }
    } catch {
      this.store = null; // keep what the old store had
      this.records_ = legacy;
    }
    this.loaded = true;
    // Loading replaced the list: put the rounds that finished meanwhile back in it, and save them.
    for (const round of this.early.splice(0)) {
      if (!this.records_.some((r) => r.endedAtMs === round.record.endedAtMs))
        this.records_ = addRecord(this.records_, round.record);
      this.persist(round);
    }
  }

  /** Saves a finished round, once the history is loaded. */
  private persist(round: StoredRound): void {
    if (!this.loaded) {
      this.early.push(round);
      return;
    }
    this.write(async (store) => {
      await store.put(round);
      if (round.detail !== null) this.detailIds.add(round.record.endedAtMs);
    }, 'This round could not be saved on the device');
    if (this.store !== null) void requestPersistence();
  }

  /** Saves a change: `change` in the database, or without one the whole list in `localStorage`. */
  private write(change: (store: RoundStore) => Promise<void>, failed: string): void {
    if (this.store === null) {
      saveHistory(this.records_, this.storage);
      return;
    }
    change(this.store).catch(() => {
      this.notify(failed);
    });
  }
}
