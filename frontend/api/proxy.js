// Vercel Function: every /api/* request (and /internal/*, see vercel.json) is served by the FinTrack API,
// started inside this function instance from bin/fintrack-api. See ./_backend.js and docs/adr/0008.

import { existsSync, readdirSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { createBackend, executable } from './_backend.js';

const here = path.dirname(fileURLToPath(import.meta.url));

/** Where `includeFiles: bin/fintrack-api` lands: next to api/ (layout kept), whatever the task root is. */
const candidates = [
  path.join(here, '..', 'bin', 'fintrack-api'),
  path.join(process.cwd(), 'bin', 'fintrack-api'),
  path.join(process.cwd(), 'frontend', 'bin', 'fintrack-api'),
];

function list(dir) {
  try {
    return `${dir}: ${readdirSync(dir).join(', ')}`;
  } catch (e) {
    return `${dir}: ${e instanceof Error ? e.message : e}`;
  }
}

function findExecutable() {
  const found = candidates.find((c) => existsSync(c));
  if (!found) {
    throw new Error(`API executable not found. Tried ${candidates.join(', ')}. `
      + `${list(process.cwd())} | ${list(path.join(here, '..'))}`);
  }
  return executable(found);
}

const backend = createBackend({ command: findExecutable, port: 18080, env: process.env });

const handle = (/** @type {Request} */ request) => backend.handle(request);

export const GET = handle;
export const HEAD = handle;
export const POST = handle;
export const PUT = handle;
export const PATCH = handle;
export const DELETE = handle;
export const OPTIONS = handle;
