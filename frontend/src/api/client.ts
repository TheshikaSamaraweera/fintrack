import { setWaking } from './serverStatus';

/**
 * Typed fetch wrapper for the FinTrack API.
 *
 * - Always uses the relative base path `/api` (Vercel rewrites it to the backend in prod,
 *   Vite proxies it in dev), so the refresh cookie stays first-party.
 * - The access token lives in memory only. The refresh token is an HttpOnly cookie.
 * - Cold starts: network errors and 502/503/504 are retried with backoff for up to ~90 s
 *   while `serverStatus` reports "waking".
 * - 401 on a protected call triggers one single-flight refresh, then one retry.
 */

export const API_BASE = '/api/v1';
const COLD_START_BUDGET_MS = 90_000;
const RETRYABLE_STATUS = new Set([502, 503, 504]);

export interface Problem {
  status: number;
  code: string;
  detail?: string;
  errors?: Record<string, string>;
}

export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly fieldErrors: Record<string, string>;

  constructor(problem: Problem) {
    super(problem.detail ?? problem.code);
    this.name = 'ApiError';
    this.status = problem.status;
    this.code = problem.code;
    this.fieldErrors = problem.errors ?? {};
  }
}

let accessToken: string | null = null;
let refreshInFlight: Promise<string | null> | null = null;
let onSessionExpired: (() => void) | null = null;

export function setAccessToken(token: string | null): void {
  accessToken = token;
}

export function hasAccessToken(): boolean {
  return accessToken !== null;
}

/** Called when a refresh fails mid-session, so the app can route to login. */
export function setSessionExpiredHandler(handler: (() => void) | null): void {
  onSessionExpired = handler;
}

/** Test seam: lets tests make backoff instant. */
export const timing = {
  sleep: (ms: number) => new Promise<void>((resolve) => setTimeout(resolve, ms)),
  now: () => Date.now(),
};

interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'DELETE';
  body?: unknown;
  headers?: Record<string, string>;
  /** Auth endpoints skip the bearer header and the refresh-on-401 logic. */
  auth?: boolean;
  signal?: AbortSignal;
}

/** fetch that survives a sleeping backend: retries network errors and gateway errors with backoff. */
async function fetchWithColdStartRetry(url: string, init: RequestInit): Promise<Response> {
  const started = timing.now();
  let delay = 1_000;
  for (;;) {
    try {
      const res = await fetch(url, init);
      if (!RETRYABLE_STATUS.has(res.status)) {
        setWaking(false);
        return res;
      }
      if (timing.now() - started + delay > COLD_START_BUDGET_MS) {
        setWaking(false);
        return res;
      }
    } catch (err) {
      if (init.signal?.aborted) throw err;
      // The device itself is offline: it isn't a sleeping server, so don't wait ~90 s (the offline queue takes over).
      if (isOffline() || timing.now() - started + delay > COLD_START_BUDGET_MS) {
        setWaking(false);
        throw new ApiError({ status: 0, code: 'NETWORK_ERROR', detail: 'Cannot reach the server. Check your connection.' });
      }
    }
    setWaking(true);
    await timing.sleep(delay);
    delay = Math.min(delay * 2, 8_000);
  }
}

function isOffline(): boolean {
  return typeof navigator !== 'undefined' && navigator.onLine === false;
}

async function toProblem(res: Response): Promise<Problem> {
  try {
    const body = (await res.json()) as Partial<Problem>;
    return { status: res.status, code: body.code ?? 'HTTP_' + res.status, detail: body.detail, errors: body.errors };
  } catch {
    return { status: res.status, code: 'HTTP_' + res.status };
  }
}

async function send(path: string, opts: RequestOptions): Promise<Response> {
  const headers: Record<string, string> = { Accept: 'application/json', ...opts.headers };
  if (opts.body !== undefined) headers['Content-Type'] = 'application/json';
  if (opts.auth !== false && accessToken) headers.Authorization = `Bearer ${accessToken}`;
  return fetchWithColdStartRetry(API_BASE + path, {
    method: opts.method ?? 'GET',
    headers,
    body: opts.body === undefined ? undefined : JSON.stringify(opts.body),
    credentials: 'same-origin',
    signal: opts.signal,
  });
}

/**
 * Exchanges the refresh cookie for a new access token. Concurrent callers share one request,
 * because the server rotates the refresh token on every use.
 */
export function refreshSession(): Promise<string | null> {
  if (!refreshInFlight) {
    refreshInFlight = (async () => {
      try {
        const res = await send('/auth/refresh', { method: 'POST', auth: false });
        if (!res.ok) {
          accessToken = null;
          return null;
        }
        const data = (await res.json()) as { accessToken: string };
        accessToken = data.accessToken;
        return accessToken;
      } finally {
        refreshInFlight = null;
      }
    })();
  }
  return refreshInFlight;
}

export async function request<T>(path: string, opts: RequestOptions = {}): Promise<T> {
  let res = await send(path, opts);
  if (res.status === 401 && opts.auth !== false) {
    const token = await refreshSession();
    if (token) {
      res = await send(path, opts);
    } else {
      onSessionExpired?.();
    }
  }
  if (!res.ok) throw new ApiError(await toProblem(res));
  if (res.status === 204) return undefined as T;
  return (await res.json()) as T;
}

/** Like {@link request}, for file downloads (CSV export): returns the body and the server's file name. */
export async function download(path: string): Promise<{ blob: Blob; filename: string | null }> {
  let res = await send(path, { headers: { Accept: '*/*' } });
  if (res.status === 401) {
    const token = await refreshSession();
    if (token) res = await send(path, { headers: { Accept: '*/*' } });
    else onSessionExpired?.();
  }
  if (!res.ok) throw new ApiError(await toProblem(res));
  const disposition = res.headers.get('Content-Disposition') ?? '';
  const filename = /filename="?([^";]+)"?/.exec(disposition)?.[1] ?? null;
  return { blob: await res.blob(), filename };
}
