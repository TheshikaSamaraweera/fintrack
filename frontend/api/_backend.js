// Runs the FinTrack API (the GraalVM native executable built and smoke-tested by CI) inside a Vercel
// Node.js function and forwards requests to it over loopback. See docs/adr/0008.
//
// One child process per function instance: started on the first request (cold start, ~1–2 s including
// Flyway's check), then reused while Vercel keeps the instance warm. The API keeps no in-process timers
// (CLAUDE.md rule 10), so being frozen between requests is harmless.

import { spawn as nodeSpawn } from 'node:child_process';
import { accessSync, chmodSync, copyFileSync, constants } from 'node:fs';

/** Not forwarded in either direction: connection-level, or recomputed by the receiving side. */
const HOP_BY_HOP = new Set([
  'connection', 'keep-alive', 'proxy-connection', 'transfer-encoding', 'te', 'trailer', 'upgrade',
  'host', 'content-length',
]);

/** Prefix the rewrite in vercel.json gives `/internal/*` (the hourly job tick) so it reaches this function. */
export const INTERNAL_PREFIX = '/api/_internal/';

/**
 * The backend path for an incoming request. vercel.json rewrites `/api/:path*` to the function with
 * `__path=<rest>`; requests that arrive without it (local tests, direct calls) keep their own path.
 * @param {URL} url
 * @returns {string} path + query, e.g. `/api/v1/accounts?archived=true`
 */
export function backendPath(url) {
  const params = new URLSearchParams(url.search);
  const rest = params.get('__path');
  params.delete('__path');
  let path = rest !== null ? `/api/${rest}` : url.pathname;
  if (path.startsWith(INTERNAL_PREFIX)) {
    path = `/internal/${path.slice(INTERNAL_PREFIX.length)}`;
  }
  const query = params.toString();
  return query ? `${path}?${query}` : path;
}

/**
 * @param {Headers} incoming
 * @returns {Headers}
 */
export function requestHeaders(incoming) {
  const out = new Headers();
  for (const [name, value] of incoming) {
    if (!HOP_BY_HOP.has(name) && name !== 'accept-encoding') {
      out.append(name, value);
    }
  }
  // fetch() would transparently decompress a compressed reply but keep its Content-Encoding header;
  // asking for identity keeps body and headers consistent. Vercel compresses towards the browser.
  out.set('accept-encoding', 'identity');
  return out;
}

/**
 * @param {Headers} incoming
 * @returns {Headers}
 */
export function responseHeaders(incoming) {
  const out = new Headers();
  for (const [name, value] of incoming) {
    if (!HOP_BY_HOP.has(name) && name !== 'content-encoding') {
      out.append(name, value); // iteration yields each Set-Cookie separately
    }
  }
  return out;
}

/** Same shape as the dev proxy and Vercel's gateway use: the app retries 503s as "Waking up the server…". */
export function unavailable() {
  return new Response(JSON.stringify({ code: 'BACKEND_UNAVAILABLE' }), {
    status: 503,
    headers: { 'content-type': 'application/json', 'retry-after': '2' },
  });
}

/**
 * The function bundle may not keep the executable bit; /tmp is the only writable place.
 * @param {string} path
 * @returns {string} a path that can be executed
 */
export function executable(path) {
  try {
    accessSync(path, constants.X_OK);
    return path;
  } catch {
    const copy = '/tmp/fintrack-api';
    try {
      accessSync(copy, constants.X_OK);
    } catch {
      copyFileSync(path, copy);
      chmodSync(copy, 0o755);
    }
    return copy;
  }
}

/**
 * @param {object} options
 * @param {string | (() => string)} options.command executable to run (a function is resolved at first start)
 * @param {string[]} [options.args]
 * @param {number} options.port loopback port the API listens on
 * @param {Record<string, string | undefined>} options.env
 * @param {number} [options.readyTimeoutMs] give up on a start after this long (then 503, retried next request)
 * @param {(msg: string) => void} [options.log]
 * @param {typeof nodeSpawn} [options.spawn]
 */
export function createBackend({
  command, args = [], port, env, readyTimeoutMs = 25_000, log = (m) => console.log(m), spawn = nodeSpawn,
}) {
  const base = `http://127.0.0.1:${port}`;
  /** @type {Promise<void> | null} */
  let starting = null;
  /** @type {import('node:child_process').ChildProcess | null} */
  let child = null;

  async function waitUntilReady(proc) {
    const deadline = Date.now() + readyTimeoutMs;
    while (Date.now() < deadline) {
      if (proc.exitCode !== null || proc.signalCode !== null) {
        throw new Error(`API exited during start (code ${proc.exitCode}, signal ${proc.signalCode})`);
      }
      try {
        const res = await fetch(`${base}/actuator/health/liveness`, { signal: AbortSignal.timeout(1_000) });
        if (res.ok) return;
      } catch {
        // not listening yet
      }
      await new Promise((r) => setTimeout(r, 50));
    }
    throw new Error(`API not ready after ${readyTimeoutMs} ms`);
  }

  function start() {
    const startedAt = Date.now();
    const proc = spawn(typeof command === 'function' ? command() : command, args, {
      env: { SPRING_PROFILES_ACTIVE: 'prod', ...env, PORT: String(port) },
      stdio: ['ignore', 'inherit', 'inherit'], // API logs go to the function's log
    });
    child = proc;
    proc.on('exit', (code, signal) => {
      log(`[fintrack] API process exited (code ${code}, signal ${signal})`);
      if (child === proc) {
        child = null;
        starting = null; // the next request starts a fresh one
      }
    });
    proc.on('error', (e) => log(`[fintrack] could not start the API: ${e.message}`));
    return waitUntilReady(proc).then(
      () => log(`[fintrack] API ready in ${Date.now() - startedAt} ms`),
      (e) => {
        proc.kill('SIGKILL');
        if (child === proc) {
          child = null;
          starting = null;
        }
        throw e;
      },
    );
  }

  /**
   * @param {Request} request
   * @returns {Promise<Response>}
   */
  async function handle(request) {
    try {
      starting ??= start();
      await starting;
    } catch (e) {
      log(`[fintrack] ${e instanceof Error ? e.message : e}`);
      return unavailable();
    }
    const method = request.method.toUpperCase();
    const body = method === 'GET' || method === 'HEAD' ? undefined : await request.arrayBuffer();
    let res;
    try {
      res = await fetch(base + backendPath(new URL(request.url)), {
        method,
        headers: requestHeaders(request.headers),
        body: body && body.byteLength > 0 ? body : undefined,
        redirect: 'manual',
      });
    } catch (e) {
      log(`[fintrack] forwarding failed: ${e instanceof Error ? e.message : e}`);
      return unavailable();
    }
    const noBody = method === 'HEAD' || res.status === 204 || res.status === 304;
    return new Response(noBody ? null : res.body, { status: res.status, headers: responseHeaders(res.headers) });
  }

  return {
    handle,
    /** For tests: stop the child process. */
    stop() {
      starting = null;
      const proc = child;
      child = null;
      proc?.kill('SIGKILL');
    },
  };
}
