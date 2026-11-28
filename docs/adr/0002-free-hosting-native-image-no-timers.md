# ADR 0002 — $0 hosting: native image, no in-process timers, same-origin API

Date: 2026-11-24 · Status: Accepted

## Context
Target cost is $0/month: Vercel Hobby (PWA), Koyeb free instance (512 MB, 0.1 vCPU, scales to
zero), Neon free Postgres (scales to zero), GitHub Actions, cron-job.org.

## Decisions
1. **GraalVM native image** for the API (`backend/Dockerfile`). A JVM Spring Boot app on 0.1 vCPU
   takes tens of seconds to start. Native starts in about a second with a small RSS. JVM mode is
   kept for local dev and tests (`Dockerfile.jvm`). CI smoke-tests the native image against real
   Postgres before pushing it.
2. **No `@Scheduled` business jobs.** `JobRunner.runDueFor(user, now)` is idempotent: a
   per-user `pg_try_advisory_xact_lock` plus a `job_run(job, user_id, run_key)` claim in the
   same transaction. It is triggered by (a) a lazy catch-up interceptor on authenticated requests,
   throttled to once per 5 minutes per user, and (b) `POST /internal/jobs/tick` from cron-job.org
   with `X-Job-Token`.
3. **Health checks never touch the DB** (`management.health.db.enabled=false`, liveness probe
   only), so wake-up pings don't wake Neon.
4. **Same-origin API via Vercel rewrite** of `/api/*`. The refresh token is an `HttpOnly;
   SameSite=Strict` cookie scoped to `/api/v1/auth`. The access token (15 min JWT, HS256 via
   Spring Security's Nimbus support, which is native-friendly) is kept in memory only. No CORS.
5. **Neon direct (non-pooled) connection.** This clarifies SPEC §14.4, which said "pooled". Flyway
   takes a session-level advisory lock that a transaction-mode pooler (PgBouncer) breaks. With
   Hikari max 3 / min idle 0, direct connections are well within Neon's limits. The runner's
   lock is transaction-scoped, so it would also work through a pooler.
6. **Cold-start UX:** the client retries network errors and 502/503/504 with backoff for up to
   about 90 s and shows "Waking up the server…". The TanStack Query cache is persisted to
   localStorage, so the last-known data renders instantly.

## Consequences
- The first request after idle is slow (container wake plus Neon wake). This is accepted, and the UX hides it.
- Native builds are slow (~5–10 min) and need about 6 GB RAM. They run in CI, not on the free instance.
- Reflection-heavy libraries are avoided in `backend/`. ML libraries live only in `ml-batch/`.
- Rate limiting is in-memory per instance (Bucket4j). It resets on restart, which is fine for a single instance.
