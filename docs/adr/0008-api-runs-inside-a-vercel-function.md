# 0008. The API runs inside a Vercel Function

Date: 2026-12-05
Status: Accepted (supersedes ADR 0007, amends ADR 0002)

## Context
ADR 0002 planned a free container host for the native API image. By December 2026 none worked for the
owner, who has no payment card: Koyeb's free plan was closed to new accounts, Render's free plan needs a
card on file, Hugging Face Docker Spaces became paid, Back4app's free container only gets a URL that
expires after 60 minutes, and Google Cloud, AWS, Azure, Oracle and Fly.io all need a card. Vercel Hobby
(already hosting the PWA) needs no card, but has no Java runtime.

The API is already a GraalVM native executable (186 MB, links only glibc and zlib) that starts in ~1 s and
keeps no in-process timers (CLAUDE.md rule 10). Tested in AWS Lambda's Node.js 22 image (Amazon Linux 2023,
the base of Vercel's Node runtime), it started and migrated a fresh database in 1.2 s.

## Decision
Serve the API from a **Vercel Node.js Function in the same project as the PWA**:
- `frontend/api/proxy.js` (logic in `api/_backend.js`) starts `bin/fintrack-api` as a child process on the
  instance's first request, waits for `/actuator/health/liveness` on loopback, and forwards every request
  (method, path, query, headers, body; all `Set-Cookie`s back). One process per function instance,
  reused while the instance is warm; concurrent cold requests share one start. If the API cannot start,
  it answers 503 `BACKEND_UNAVAILABLE`, which the PWA already retries as "Waking up the server…", and the
  next request starts it again.
- `vercel.json` rewrites `/api/:path*` and `/internal/:path*` (the hourly tick) to the function and bundles
  the executable with it (`includeFiles`; under the 250 MB function limit).
- The executable is the one CI smoke-tested: `deploy-api.yml` extracts it from the image, publishes it as the
  GitHub release `api-latest` (`fintrack-api.gz` + SHA-256), then calls a Vercel deploy hook. The Vercel
  build (`scripts/fetch-api.mjs`) downloads it, checks the hash and fails the build if it is missing.
- The database moves to Neon AWS US East 1, next to Vercel's default function region.
- Same image, same environment variables: moving back to a container host stays configuration only.

## Consequences
- No card, $0. Cold start of the API is 1–3 s (instead of up to a minute on container free tiers).
  Warm requests add ~2 ms of loopback forwarding.
- Each function instance has its own API process and Hikari pool (max 3); several warm instances can hold
  several pools. Fine for personal use on Neon's free connection limits.
- Request and response bodies are capped at 4.5 MB (CSV export of a personal ledger stays far below).
- The in-memory login rate limit counts per instance, so it is weaker than on one long-lived server.
- A frozen instance's pooled connections can be closed by Neon while idle; Hikari validates on borrow.
- Frontend and API deploy together; after a backend push the site briefly runs the previous API until the
  deploy hook build finishes (~3–5 min after `Deploy API`).
- Vercel Hobby is for non-commercial use; this is a personal app.
