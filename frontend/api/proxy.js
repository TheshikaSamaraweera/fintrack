// Vercel Function: every /api/* request (and /internal/*, see vercel.json) is served by the FinTrack API,
// started inside this function instance from bin/fintrack-api. See ./_backend.js and docs/adr/0008.

import path from 'node:path';
import { createBackend, executable } from './_backend.js';

const backend = createBackend({
  command: () => executable(path.join(process.cwd(), 'bin', 'fintrack-api')),
  port: 18080,
  env: process.env,
});

const handle = (/** @type {Request} */ request) => backend.handle(request);

export const GET = handle;
export const HEAD = handle;
export const POST = handle;
export const PUT = handle;
export const PATCH = handle;
export const DELETE = handle;
export const OPTIONS = handle;
