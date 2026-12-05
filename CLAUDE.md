# CLAUDE.md — Personal Finance Tracker

Standing instructions for Claude Code. The full product and technical spec is in `docs/SPEC.md`. Read it before starting any phase.

## What this is
A personal finance tracker: envelope-style accounts funded from monthly income, fixed daily spending limits, pattern-based overspend alerts, and savings goals ("achievements"). Web backend + **mobile-first PWA frontend** (no native app).

## Stack (do not change without asking)
- **Backend:** Java 21, Spring Boot 3.x, Spring Modulith, Spring Web, Spring Data JPA, Spring Security (JWT), Bean Validation, Flyway, PostgreSQL 16, Maven.
- **Tests:** JUnit 5, AssertJ, Testcontainers (PostgreSQL), Spring Modulith `ApplicationModules.verify()`.
- **Frontend:** React 18 + TypeScript (strict) + Vite, Tailwind CSS, TanStack Query, React Router, React Hook Form + Zod, Recharts, `big.js` for money display math, `vite-plugin-pwa`.
- **Local env:** Docker Compose (Postgres + backend + frontend dev server).
- **CI/CD:** GitHub Actions (build, test, lint, native image, deploy). Images pushed to GitHub Container Registry.
- **Production build:** the API ships as a **GraalVM native image** (Spring Boot AOT) so it starts in about a second and fits in 512 MB RAM. JVM mode is for local dev and tests.
- **Free hosting (see `docs/SPEC.md` §14):** frontend on Vercel (Hobby), API as a GraalVM native executable run inside a Vercel Function next to the PWA (free hosts for containers need a card; ADRs 0007, 0008), PostgreSQL on Neon free, scheduled jobs and ML training on GitHub Actions, external cron via cron-job.org.

## Repo layout
```
/backend     Spring Boot API (modular monolith, native-image compatible)
/ml-batch    Plain Java CLI (JVM, not native) for nightly ML training/scoring, run by GitHub Actions
/frontend    React PWA
/docs        SPEC.md and ADRs (docs/adr/NNNN-title.md)
docker-compose.yml
.github/workflows/
```

## Backend module boundaries (Spring Modulith)
Top-level packages under `com.fintrack`: `identity`, `profile`, `ledger`, `budgeting`, `accounts`, `transactions`, `goals`, `insights`, `notifications`, `shared`.
- Modules talk via public API interfaces or application events. **Never** access another module's repositories or entities.
- Internal classes go in `internal` sub-packages.
- `shared` holds only value types (`Money`, `BusinessDate`), base exceptions, and utilities.

## Non-negotiable rules
1. **Money:** `BigDecimal`, scale 2, `RoundingMode.HALF_EVEN`, wrapped in a `Money` value object. DB: `NUMERIC(19,2)`. JSON: amounts are **strings** (`"1500.00"`). Never use `double`/`float` for money, in Java or TypeScript.
2. **Ledger is the source of truth.** Balances are always derived from postings. No mutable balance columns, except summary tables that are clearly derived and rebuildable.
3. **Immutability:** journals and postings are never updated or deleted. Edits = reversal journal + new journal. Deletes = reversal journal.
4. **Every journal balances:** postings sum to exactly zero. Enforce in code and cover with tests.
5. **Time zones:** every user has an IANA time zone. "Day", "week", and "month" are computed in the user's time zone. Store `occurred_at` as `timestamptz` plus a derived `business_date` (`DATE`). Never use the server default time zone. Inject `java.time.Clock` everywhere for testability.
6. **Data isolation:** every query is scoped by the authenticated `userId`. Never accept `userId` from the request body.
7. **Idempotency:** `POST` endpoints that create transactions/journals accept an `Idempotency-Key` header.
8. **Errors:** RFC 7807 `ProblemDetail` responses with a stable `code` field.
9. **Schema changes only via Flyway migrations.** Never edit an applied migration.

## Free-hosting rules (the API sleeps when idle — design for it)
10. **No reliance on in-process timers.** Do not use `@Scheduled` for business jobs. Day/week/month closes run through (a) **lazy catch-up** on each authenticated request for that user and (b) `POST /internal/jobs/tick`, called hourly by an external cron with a secret header. Both paths call the same idempotent `JobRunner`.
11. **Health endpoint must not touch the database** (`/actuator/health/liveness` only), so wake-up pings don't keep Neon awake and burn compute hours.
12. **Native-image compatible API:** avoid reflection-heavy libraries in `/backend`; add runtime hints where needed; CI must build and smoke-test the native image. ML libraries (Tribuo) live **only** in `/ml-batch`.
13. **Small footprint:** Hikari max pool 3, minimum idle 0; no Redis; in-memory rate limiting.
14. **Portable:** everything runs from one Docker image + a standard Postgres URL, so the app can move to another host by changing env vars only.

## Workflow
- Work **one phase at a time** as defined in `docs/SPEC.md` §11. Do not start the next phase until the current phase's acceptance criteria pass.
- Before coding a phase: write a short plan (files, migrations, endpoints, tests) and wait for approval.
- Write domain tests first for business rules (daily limit, day close, month close, ledger balancing, goal math).
- After each phase: run the full test suite, update `docs/SPEC.md` if behavior was clarified, and record significant decisions as an ADR.
- Keep commits small and conventional (`feat:`, `fix:`, `test:`, `refactor:`, `docs:`).

## Commands
```
docker compose up -d db                 # start Postgres
cd backend && ./mvnw verify             # build + all tests
cd backend && ./mvnw spring-boot:run    # run API on :8080
cd frontend && npm run dev              # run PWA on :5173
cd frontend && npm run lint && npm run test
cd backend && ./mvnw -Pnative native:compile   # native image (needs GraalVM 21)
cd ml-batch && ./mvnw package && java -jar target/ml-batch.jar train   # run ML batch locally
```

## Frontend rules
- Mobile-first: design at 360–430px width first; desktop is a centered max-width column.
- Bottom navigation, thumb-reachable primary actions, quick-add as a floating button + bottom sheet.
- The server owns all money calculations. The frontend only displays values and never computes a balance that gets persisted.
- All API calls go through a typed client in `src/api/` using the **relative base path `/api`**. In production Vercel rewrites `/api/*` to the backend, so cookies stay first-party and no CORS is needed. Server state lives in TanStack Query, not in global stores.
- Handle backend cold starts: retry with backoff on 502/503/504/network errors for up to ~90 s, showing a "Waking up the server…" state instead of an error. Persist the TanStack Query cache so the last-known data shows instantly while the API wakes.
- Accessible: semantic HTML, labels on inputs, color is never the only signal (saved/exceeded also shown with text/icon).
