// Vercel build step: download the API executable that CI built and smoke-tested (GitHub release
// `api-latest`, published by .github/workflows/deploy-api.yml), check its SHA-256 and place it at
// bin/fintrack-api, where api/proxy.js runs it. See docs/adr/0008.
//
//   API_BINARY_URL   override the download URL (the .gz asset); defaults to the GitHub release of the
//                    repository Vercel builds (VERCEL_GIT_REPO_OWNER / VERCEL_GIT_REPO_SLUG)
//   SKIP_API_BINARY  set to 1 to build only the PWA (local builds, CI)

import { createHash } from 'node:crypto';
import { chmodSync, mkdirSync, writeFileSync } from 'node:fs';
import { gunzipSync } from 'node:zlib';

const OUT = 'bin/fintrack-api';

if (process.env.SKIP_API_BINARY === '1') {
  console.log('[fetch-api] SKIP_API_BINARY=1, not downloading the API');
  process.exit(0);
}

const owner = process.env.VERCEL_GIT_REPO_OWNER;
const repo = process.env.VERCEL_GIT_REPO_SLUG;
const url = process.env.API_BINARY_URL
  ?? (owner && repo ? `https://github.com/${owner}/${repo}/releases/download/api-latest/fintrack-api.gz` : null);
if (!url) {
  console.error('[fetch-api] Set API_BINARY_URL, or build on Vercel from the GitHub repository.');
  process.exit(1);
}

async function download(u) {
  const res = await fetch(u, { redirect: 'follow' });
  if (!res.ok) {
    throw new Error(`GET ${u} → ${res.status}. Has the "Deploy API" workflow published the api-latest release?`);
  }
  return Buffer.from(await res.arrayBuffer());
}

let gz;
let expected;
try {
  gz = await download(url);
  expected = (await download(`${url}.sha256`)).toString().trim().split(/\s+/)[0];
} catch (e) {
  console.error(`[fetch-api] ${e instanceof Error ? e.message : e}`);
  process.exit(1);
}
const actual = createHash('sha256').update(gz).digest('hex');
if (actual !== expected) {
  console.error(`[fetch-api] SHA-256 mismatch: expected ${expected}, got ${actual}`);
  process.exit(1);
}
const binary = gunzipSync(gz);
mkdirSync('bin', { recursive: true });
writeFileSync(OUT, binary);
chmodSync(OUT, 0o755);
console.log(`[fetch-api] ${OUT}: ${(binary.length / 1048576).toFixed(0)} MB, sha256(gz) ${actual}`);
