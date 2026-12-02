import { useCallback, useEffect, useState } from 'react';
import { expensesApi } from '../api/endpoints';
import { flush, list, subscribe, type FlushResult, type QueuedExpense } from '../lib/offlineQueue';

/** The queued expenses, kept current as items are added, synced or rejected. */
export function useOfflineQueue() {
  const [items, setItems] = useState<QueuedExpense[]>([]);
  useEffect(() => {
    let alive = true;
    const load = () =>
      list()
        .then((all) => alive && setItems(all))
        .catch(() => undefined); // IndexedDB unavailable (private mode): nothing queued
    void load();
    const unsubscribe = subscribe(load);
    return () => {
      alive = false;
      unsubscribe();
    };
  }, []);
  const sync = useCallback((): Promise<FlushResult> => flush((body, key) => expensesApi.create(body, key)), []);
  return {
    items,
    pending: items.filter((i) => i.status === 'pending'),
    failed: items.filter((i) => i.status === 'failed'),
    sync,
  };
}
