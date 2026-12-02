import { ApiError } from '../api/client';
import type { ExpenseRequest } from '../api/types';

/**
 * Offline expense queue (SPEC §8.3). Expenses added without a connection are kept in IndexedDB with the
 * Idempotency-Key they were created with and the time they were added, and sent later, oldest first.
 * Retrying with the same key means the server records each expense once, however often a flush is
 * interrupted. A request the server rejects (4xx, e.g. PERIOD_CLOSED after a month close) is kept as
 * "needs attention" for the user to re-date or discard; it is never retried by itself.
 */

export interface QueuedExpense {
  key: string;
  body: ExpenseRequest;
  addedAt: string;
  status: 'pending' | 'failed';
  error?: { code: string; message: string };
}

const DB = 'fintrack-offline';
const STORE = 'expenses';
const listeners = new Set<() => void>();

function open(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const req = indexedDB.open(DB, 1);
    req.onupgradeneeded = () => req.result.createObjectStore(STORE, { keyPath: 'key' });
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
}

async function tx<T>(mode: IDBTransactionMode, run: (store: IDBObjectStore) => IDBRequest<T> | undefined): Promise<T> {
  const db = await open();
  try {
    return await new Promise<T>((resolve, reject) => {
      const t = db.transaction(STORE, mode);
      const req = run(t.objectStore(STORE));
      t.oncomplete = () => resolve(req ? req.result : (undefined as T));
      t.onerror = () => reject(t.error);
      t.onabort = () => reject(t.error);
    });
  } finally {
    db.close();
  }
}

function changed() {
  listeners.forEach((l) => l());
}

export function subscribe(listener: () => void): () => void {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

/** Oldest first. */
export async function list(): Promise<QueuedExpense[]> {
  const all = await tx<QueuedExpense[]>('readonly', (s) => s.getAll() as IDBRequest<QueuedExpense[]>);
  return all.sort((a, b) => a.addedAt.localeCompare(b.addedAt));
}

/**
 * Queues an expense. A "now" expense (no occurredAt) is stamped with the current time, so it keeps the day it
 * was spent on even if it syncs tomorrow.
 */
export async function enqueue(body: ExpenseRequest, key: string, now = new Date()): Promise<QueuedExpense> {
  const item: QueuedExpense = {
    key,
    body: { ...body, occurredAt: body.occurredAt ?? now.toISOString() },
    addedAt: now.toISOString(),
    status: 'pending',
  };
  await tx('readwrite', (s) => s.put(item));
  changed();
  return item;
}

export async function remove(key: string): Promise<void> {
  await tx('readwrite', (s) => s.delete(key));
  changed();
}

/** "Record it today": re-dates a rejected item to now with a new key, and queues it again. */
export async function redateToNow(key: string, newKey: string, now = new Date()): Promise<void> {
  const item = (await list()).find((i) => i.key === key);
  if (!item) return;
  await tx('readwrite', (s) => {
    s.delete(key);
    return s.put({ ...item, key: newKey, body: { ...item.body, occurredAt: now.toISOString() }, status: 'pending', error: undefined });
  });
  changed();
}

async function markFailed(item: QueuedExpense, error: ApiError): Promise<void> {
  await tx('readwrite', (s) => s.put({ ...item, status: 'failed', error: { code: error.code, message: error.message } }));
  changed();
}

export interface FlushResult {
  synced: number;
  failed: number;
  /** true when it stopped early because the server or network is unavailable */
  interrupted: boolean;
}

let inFlight: Promise<FlushResult> | null = null;

/**
 * Sends pending items oldest first. Stops at the first network/server error (keeping the rest for later).
 * One flush at a time in this tab; across tabs the Idempotency-Key keeps duplicates out.
 */
export function flush(send: (body: ExpenseRequest, key: string) => Promise<unknown>): Promise<FlushResult> {
  inFlight ??= (async () => {
    const result: FlushResult = { synced: 0, failed: 0, interrupted: false };
    try {
      for (const item of await list()) {
        if (item.status !== 'pending') continue;
        try {
          await send(item.body, item.key);
          await remove(item.key);
          result.synced++;
        } catch (err) {
          if (err instanceof ApiError && err.status >= 400 && err.status < 500 && err.status !== 401 && err.status !== 429) {
            await markFailed(item, err);
            result.failed++;
          } else {
            result.interrupted = true;
            break;
          }
        }
      }
      return result;
    } finally {
      inFlight = null;
    }
  })();
  return inFlight;
}

/** True when the error means "couldn't reach the server", so queueing is the right fallback. */
export function isOfflineError(err: unknown): boolean {
  return err instanceof ApiError ? err.status === 0 : err instanceof TypeError;
}
