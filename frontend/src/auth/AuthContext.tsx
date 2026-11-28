import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { refreshSession, setAccessToken, setSessionExpiredHandler } from '../api/client';
import { authApi } from '../api/endpoints';
import type { AuthResponse } from '../api/types';
import { clearPersistedCache } from '../queryClient';

import { AuthContext, type AuthState, type Status } from './context';

/** Hint that a refresh cookie probably exists, so a cold reload can show cached data optimistically. */
const SESSION_HINT = 'fintrack.hasSession';

function readHint(): boolean {
  try {
    return localStorage.getItem(SESSION_HINT) === '1';
  } catch {
    return false;
  }
}

function writeHint(on: boolean): void {
  try {
    if (on) localStorage.setItem(SESSION_HINT, '1');
    else localStorage.removeItem(SESSION_HINT);
  } catch {
    /* storage unavailable (private mode): fine, we just lose the optimistic restore */
  }
}

export function AuthProvider({ children }: { children: ReactNode }) {
  const queryClient = useQueryClient();
  // With a session hint we start "authenticated" so cached screens render instantly while the
  // API (maybe asleep) is woken by the silent refresh below.
  const [status, setStatus] = useState<Status>(() => (readHint() ? 'authenticated' : 'restoring'));

  const endSession = useCallback(() => {
    setAccessToken(null);
    writeHint(false);
    queryClient.clear();
    clearPersistedCache();
    setStatus('anonymous');
  }, [queryClient]);

  useEffect(() => {
    setSessionExpiredHandler(endSession);
    let cancelled = false;
    refreshSession()
      .then((token) => {
        if (cancelled) return;
        if (token) setStatus('authenticated');
        else endSession();
      })
      .catch(() => {
        // Network unreachable even after cold-start retries: keep showing cached data if we have it.
        if (!cancelled && !readHint()) setStatus('anonymous');
      });
    return () => {
      cancelled = true;
      setSessionExpiredHandler(null);
    };
  }, [endSession]);

  const start = useCallback((res: AuthResponse) => {
    setAccessToken(res.accessToken ?? null);
    writeHint(true);
    setStatus('authenticated');
  }, []);

  const value = useMemo<AuthState>(
    () => ({
      status,
      login: async (c) => start(await authApi.login(c)),
      register: async (c) => {
        queryClient.clear();
        start(await authApi.register(c));
      },
      logout: async () => {
        try {
          await authApi.logout();
        } finally {
          endSession();
        }
      },
    }),
    [status, start, endSession, queryClient],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}
