// @vitest-environment node
// The Vercel function's API launcher and proxy, against a stand-in API process (a small Node HTTP server
// started exactly like the native executable: spawned, PORT from the environment, liveness polled).

import { afterEach, beforeAll, describe, expect, it } from 'vitest';
import { chmodSync, mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { backendPath, createBackend, requestHeaders, responseHeaders } from './_backend.js';

const FAKE_API = `#!/usr/bin/env node
const http = require('node:http');
const zlib = require('node:zlib');
let calls = 0;
http.createServer((req, res) => {
  const chunks = [];
  req.on('data', (c) => chunks.push(c));
  req.on('end', () => {
    if (req.url === '/actuator/health/liveness') { res.end('{"status":"UP"}'); return; }
    calls++;
    if (req.url === '/api/v1/cookies') {
      res.setHeader('Set-Cookie', ['a=1; Path=/; HttpOnly', 'b=2; Path=/api/v1/auth; Secure']);
      res.end('ok');
      return;
    }
    if (req.url === '/api/v1/empty') { res.statusCode = 204; res.end(); return; }
    if (req.url === '/api/v1/crash') { process.exit(3); }
    if (req.url === '/api/v1/gzip' && /gzip/.test(req.headers['accept-encoding'] || '')) {
      res.setHeader('Content-Encoding', 'gzip');
      res.end(zlib.gzipSync('compressed'));
      return;
    }
    res.setHeader('Content-Type', 'application/json');
    res.end(JSON.stringify({
      method: req.method, url: req.url, headers: req.headers, body: Buffer.concat(chunks).toString(),
      calls, pid: process.pid, env: process.env.SPRING_PROFILES_ACTIVE, secret: process.env.JWT_SECRET,
    }));
  });
}).listen(Number(process.env.PORT), '127.0.0.1');
`;

let dir;
let backend;
let nextPort = 18500 + Math.floor(Math.random() * 400);
const logs = [];

function script(name, content) {
  const file = path.join(dir, name);
  writeFileSync(file, content);
  chmodSync(file, 0o755);
  return file;
}

function make(command, options = {}) {
  backend = createBackend({
    command, port: nextPort++, env: { ...process.env, JWT_SECRET: 's3cret' }, log: (m) => logs.push(m),
    ...options,
  });
  return backend;
}

const req = (url, init) => new Request(`https://fintrack.example${url}`, init);

beforeAll(() => {
  dir = mkdtempSync(path.join(tmpdir(), 'fintrack-proxy-'));
});

afterEach(() => {
  backend?.stop();
  logs.length = 0;
});

describe('backendPath', () => {
  it('rebuilds the API path from the rewrite parameter and keeps the query', () => {
    expect(backendPath(new URL('https://x/api/proxy?__path=v1/accounts&archived=true')))
      .toBe('/api/v1/accounts?archived=true');
  });

  it('maps the internal prefix back to /internal', () => {
    expect(backendPath(new URL('https://x/api/proxy?__path=_internal/jobs/tick'))).toBe('/internal/jobs/tick');
    expect(backendPath(new URL('https://x/api/_internal/jobs/tick'))).toBe('/internal/jobs/tick');
  });

  it('uses the request path when there is no rewrite parameter', () => {
    expect(backendPath(new URL('https://x/api/v1/ping'))).toBe('/api/v1/ping');
  });
});

describe('headers', () => {
  it('drops hop-by-hop headers and asks the API for an uncompressed reply', () => {
    const h = requestHeaders(new Headers({
      host: 'fintrack.example', connection: 'keep-alive', 'accept-encoding': 'gzip, br',
      authorization: 'Bearer t', 'x-forwarded-for': '203.0.113.9', 'idempotency-key': 'k1',
    }));
    expect(h.get('host')).toBeNull();
    expect(h.get('connection')).toBeNull();
    expect(h.get('accept-encoding')).toBe('identity');
    expect(h.get('authorization')).toBe('Bearer t');
    expect(h.get('x-forwarded-for')).toBe('203.0.113.9');
    expect(h.get('idempotency-key')).toBe('k1');
  });

  it('keeps every Set-Cookie of a reply', () => {
    const incoming = new Headers();
    incoming.append('set-cookie', 'a=1');
    incoming.append('set-cookie', 'b=2');
    incoming.append('transfer-encoding', 'chunked');
    const h = responseHeaders(incoming);
    expect(h.getSetCookie()).toEqual(['a=1', 'b=2']);
    expect(h.get('transfer-encoding')).toBeNull();
  });
});

describe('createBackend', () => {
  it('starts the API once and forwards method, path, query, headers and body', async () => {
    const b = make(script('api.js', FAKE_API));
    const res = await b.handle(req('/api/proxy?__path=v1/expenses&x=1', {
      method: 'POST', body: '{"amount":"12.50"}',
      headers: { 'content-type': 'application/json', 'idempotency-key': 'e1', 'x-forwarded-for': '203.0.113.9' },
    }));
    expect(res.status).toBe(200);
    const echo = await res.json();
    expect(echo).toMatchObject({ method: 'POST', url: '/api/v1/expenses?x=1', body: '{"amount":"12.50"}' });
    expect(echo.headers).toMatchObject({
      'content-type': 'application/json', 'idempotency-key': 'e1', 'x-forwarded-for': '203.0.113.9',
    });
    expect(echo.env).toBe('prod');
    expect(echo.secret).toBe('s3cret');

    const again = await (await b.handle(req('/api/proxy?__path=v1/ping'))).json();
    expect(again.pid).toBe(echo.pid); // the same process serves the warm instance
    expect(again.calls).toBe(2);
    expect(logs.filter((l) => l.includes('API ready'))).toHaveLength(1);
  });

  it('starts only one process for concurrent cold requests', async () => {
    const b = make(script('api-concurrent.js', FAKE_API));
    const replies = await Promise.all([1, 2, 3, 4].map(() => b.handle(req('/api/proxy?__path=v1/ping'))));
    const pids = new Set(await Promise.all(replies.map(async (r) => (await r.json()).pid)));
    expect(pids.size).toBe(1);
  });

  it('passes several cookies, empty replies and uncompressed bodies through', async () => {
    const b = make(script('api-cookies.js', FAKE_API));
    const cookies = await b.handle(req('/api/proxy?__path=v1/cookies'));
    expect(cookies.headers.getSetCookie()).toEqual(['a=1; Path=/; HttpOnly', 'b=2; Path=/api/v1/auth; Secure']);

    const empty = await b.handle(req('/api/proxy?__path=v1/empty', { method: 'DELETE' }));
    expect(empty.status).toBe(204);
    expect(await empty.text()).toBe('');

    const plain = await b.handle(req('/api/proxy?__path=v1/gzip', { headers: { 'accept-encoding': 'gzip' } }));
    expect(plain.headers.get('content-encoding')).toBeNull();
    expect(await plain.json()).toMatchObject({ url: '/api/v1/gzip' });
  });

  it('answers 503 when the API cannot start, and tries again on the next request', async () => {
    const file = script('api-flaky.js', '#!/usr/bin/env node\nprocess.exit(1);\n');
    const b = make(file);
    const res = await b.handle(req('/api/proxy?__path=v1/ping'));
    expect(res.status).toBe(503);
    expect(await res.json()).toEqual({ code: 'BACKEND_UNAVAILABLE' });

    writeFileSync(file, FAKE_API); // e.g. the database came back
    const retry = await b.handle(req('/api/proxy?__path=v1/ping'));
    expect(retry.status).toBe(200);
  });

  it('answers 503 when the executable is missing', async () => {
    const b = make(() => {
      throw new Error('bin/fintrack-api not found');
    });
    expect((await b.handle(req('/api/proxy?__path=v1/ping'))).status).toBe(503);
    expect(logs.join('\n')).toContain('not found');
  });

  it('gives up on a start that never becomes ready', async () => {
    const b = make(script('api-hang.js', '#!/usr/bin/env node\nsetInterval(() => {}, 1000);\n'), {
      readyTimeoutMs: 300,
    });
    expect((await b.handle(req('/api/proxy?__path=v1/ping'))).status).toBe(503);
    expect(logs.join('\n')).toContain('not ready');
  });

  it('restarts the API after it dies', async () => {
    const b = make(script('api-crash.js', FAKE_API));
    const first = await (await b.handle(req('/api/proxy?__path=v1/ping'))).json();
    expect((await b.handle(req('/api/proxy?__path=v1/crash'))).status).toBe(503);
    await new Promise((r) => setTimeout(r, 100)); // let the exit event arrive
    const second = await (await b.handle(req('/api/proxy?__path=v1/ping'))).json();
    expect(second.pid).not.toBe(first.pid);
  });
});
