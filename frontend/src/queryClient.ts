import { QueryClient } from '@tanstack/react-query';
import { createSyncStoragePersister } from '@tanstack/query-sync-storage-persister';
import { ApiError } from './api/client';

export const PERSIST_KEY = 'fintrack.queryCache';
/** Bump when cached data shapes change, so stale caches are discarded. */
export const CACHE_BUSTER = 'v1';
export const CACHE_MAX_AGE = 1000 * 60 * 60 * 24 * 7;

export function createQueryClient(): QueryClient {
  return new QueryClient({
    defaultOptions: {
      queries: {
        staleTime: 30_000,
        gcTime: CACHE_MAX_AGE,
        // Cold-start retries happen inside the API client; only retry other transient failures once.
        retry: (count, error) => !(error instanceof ApiError && error.status >= 400 && error.status < 500) && count < 1,
        refetchOnWindowFocus: true,
      },
    },
  });
}

function safeStorage(): Storage | undefined {
  try {
    return typeof window !== 'undefined' ? window.localStorage : undefined;
  } catch {
    return undefined;
  }
}

export const persister = createSyncStoragePersister({ storage: safeStorage(), key: PERSIST_KEY });

export function clearPersistedCache(): void {
  try {
    safeStorage()?.removeItem(PERSIST_KEY);
  } catch {
    /* ignore */
  }
}
