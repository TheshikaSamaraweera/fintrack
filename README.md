# FinTrack — personal finance tracker

Envelope-style accounts funded from monthly income, fixed daily spending limits, pattern-based
overspend alerts, and savings goals. Mobile-first PWA + REST API, hosted for $0/month.

- Product & technical spec: [`docs/SPEC.md`](docs/SPEC.md)
- Standing engineering rules: [`CLAUDE.md`](CLAUDE.md)
- Architecture decisions: [`docs/adr/`](docs/adr)

| Path | What |
|---|---|
| `backend/` | Java 21 · Spring Boot 3.5 · Spring Modulith modular monolith · PostgreSQL · ships as a GraalVM native image |
| `frontend/` | React 18 · TypeScript · Vite · Tailwind · TanStack Query · installable PWA |
| `ml-batch/` | Plain-JVM CLI for nightly ML jobs (Phase 4), run by GitHub Actions |
| `.github/workflows/` | `ci.yml`, `deploy-api.yml`, `backup.yml` |

**Status:** Phase 4 (ML) — a nightly GitHub Actions job (`/ml-batch`, Tribuo) learns each account's spending pattern, adds explained ML alerts next to the rule alerts, forecasts month-end spend, and learns category suggestions from your own notes; the API only reads the results. Phases 0–3 (foundation, MVP core, insights & goals, habits & reliability) done.

---

## Run locally

Prerequisites: JDK 21, Node 22+, Docker.

```bash
# 1. Postgres (use DB_PORT=5433 if you already run Postgres on 5432)
docker compose up -d db

# 2. API on :8080  (profile "local" is the default; dev secrets are in application-local.yml)
cd backend && ./mvnw spring-boot:run
#    with DB_PORT=5433:  DATABASE_URL=jdbc:postgresql://localhost:5433/fintrack ./mvnw spring-boot:run

# 3. PWA on :5173 (proxies /api to :8080)
cd frontend && npm install && npm run dev
```

Open http://localhost:5173 (use your browser's device toolbar at ~390 px width).

**Demo data:** on first start the `local` profile creates `demo@fintrack.local` / `demo-password-123` with 60 days
of history (two accounts with daily limits, salary, a goal, a few deliberate spikes), so summaries, the heatmap and
spending alerts have something to show. It moves the local server's clock day by day while it seeds (about 15 s).
Turn it off with `DEMO_ENABLED=false`.

Everything in containers instead: `docker compose up --build`.

Useful:

```bash
cd backend && ./mvnw verify                  # build + all tests (needs Docker for Testcontainers)
cd frontend && npm run lint && npm run typecheck && npm test
cd frontend && npm run gen:api               # regenerate src/api/schema.d.ts from the running API
cd frontend && npm run e2e                   # Playwright mobile smoke test (API must be running on :8080)
#   no Playwright browsers installed? use your Chrome:  PW_CHANNEL=chrome npm run e2e
curl -X POST localhost:8080/internal/jobs/tick -H 'X-Job-Token: local-dev-job-token'
cd backend && docker build -t fintrack-api:native .   # native image (slow: ~5–10 min, ~6 GB RAM)
```

---

## Deploy for free

Topology (SPEC §14, ADR 0008): one **Vercel** project serves the PWA and, from a Vercel Function, the API:
`api/proxy.js` starts the native API executable (built and smoke-tested by CI) inside the function and
forwards `/api/*` to it. **Neon** free Postgres. **cron-job.org** calls the hourly job tick.
**GitHub Actions** builds, tests and publishes. No payment card is needed anywhere.

Free-tier limits change. Re-check each provider's current free plan before relying on it.

### 1. GitHub
1. Push this repo to GitHub (public repos get unlimited Actions minutes).
2. Push to `main` once. `CI` runs, and `Deploy API` builds the native image, smoke-tests it, pushes
   `ghcr.io/<your-user>/fintrack-api` and publishes the executable as the release **`api-latest`**
   (`fintrack-api.gz` + `.sha256`). Vercel downloads it from there.

### 2. Neon (database)
1. Create a project in **AWS US East 1** (next to Vercel's default function region). Postgres 16.
2. Copy the **direct** connection string (turn *Connection pooling* **off**). Each function instance keeps
   at most 3 connections, and Flyway's migration lock needs a session-level connection, which a
   transaction-mode pooler breaks.
3. Convert it to JDBC form. From `postgresql://USER:PASSWORD@HOST/DB?sslmode=require` you get:
   - `DATABASE_URL=jdbc:postgresql://HOST/DB?sslmode=require`
   - `DATABASE_USERNAME=USER`
   - `DATABASE_PASSWORD=PASSWORD`

### 3. Vercel (PWA + API)
1. Vercel → **Add New → Project** → import the repo → **Root Directory: `frontend`** (preset: Vite).
   `vercel.json` sets the build (`scripts/fetch-api.mjs` downloads and checks the API executable,
   then `npm run build`), bundles the executable with `api/proxy.js` and routes `/api/*` and `/internal/*` to it.
2. Environment variables (Settings → Environment Variables; pasting a `.env` block fills several rows):

   | Variable | Value |
   |---|---|
   | `DATABASE_URL` / `DATABASE_USERNAME` / `DATABASE_PASSWORD` | from Neon (step 2) |
   | `JWT_SECRET` | random, ≥ 32 bytes: `openssl rand -base64 48` |
   | `JOB_TOKEN` | random: `openssl rand -hex 32` |
   | `APP_BASE_URL` | your `https://<project>.vercel.app` URL (the contact push services see) |
   | `VAPID_PUBLIC_KEY` / `VAPID_PRIVATE_KEY` | Web Push keys, see below (optional: without them push is off) |

   `SPRING_PROFILES_ACTIVE=prod` is the default inside the function.

   Generate the VAPID pair once (base64url, public = 65-byte point, private = 32-byte scalar):
   ```
   openssl ecparam -name prime256v1 -genkey -noout -out vapid.pem
   openssl ec -in vapid.pem -pubout -outform DER | tail -c 65 | base64 -w0 | tr '+/' '-_' | tr -d '='; echo   # public
   openssl ec -in vapid.pem -outform DER | tail -c +8 | head -c 32 | base64 -w0 | tr '+/' '-_' | tr -d '='; echo  # private
   rm vapid.pem
   ```
   The API checks the pair at startup and refuses to start if it doesn't match.
3. Deploy, then open `https://<project>.vercel.app/api/v1/ping`. It should return `{"status":"ok",…}`
   (the first call after idle takes 1–3 s while the function starts the API and connects to Neon).
4. So that a new API is deployed without a frontend commit: Vercel → Settings → Git → **Deploy Hooks** →
   create one for `main`, then in GitHub → Settings → Secrets and variables → Actions add
   - secret `VERCEL_DEPLOY_HOOK_URL`: that hook URL
   - variable `API_BASE_URL`: `https://<project>.vercel.app` (enables the post-deploy smoke test)
5. Open the URL on your phone, register, finish the profile step, then use **Add to Home Screen**.

The API is same-origin with the PWA. That is why the `SameSite=Strict` refresh cookie works and no
CORS configuration is needed.

### Push on your phone
Open Settings → Notifications → **Turn on here**, allow notifications, then **Send a test**.
On Android this works in Chrome and in the installed app. On iPhone/iPad (iOS 16.4+) add the app to the
Home Screen first and turn push on from the installed app.

### 4. cron-job.org (hourly tick)
Create a job:
- URL: `https://<project>.vercel.app/internal/jobs/tick`, method **POST**
- Header: `X-Job-Token: <JOB_TOKEN>`
- Schedule: every hour

It wakes the API and runs due day/week/month closes, due bills and reminders (evening, salary, FD maturity)
for every user, so time-based notifications arrive within the hour. Missed ticks are harmless:
each request also runs a lazy catch-up for its user, and every job is idempotent.

### 5. Backups (optional, recommended)
GitHub secrets `BACKUP_DATABASE_URL` (the Neon `postgresql://…` URI) and `BACKUP_PASSPHRASE`, plus
repository variable `BACKUPS_ENABLED=true`. `backup.yml` then makes a weekly encrypted dump,
kept as a 14-day workflow artifact. This is in addition to Neon's own restore window.

### 6. Nightly ML job (optional)
`ml-nightly.yml` runs `/ml-batch` every day at 01:30 UTC (07:00 in Colombo), in a few minutes.
1. After the API has started once (so migration V15 exists), create the job's own limited role, with a
   password of your own: `psql "<Neon postgresql:// URI>" -v ml_password="'<password>'" -f docs/ml-batch-role.sql`.
   It can read spending data and write only the ML tables.
2. GitHub secrets: `ML_DATABASE_URL` (`jdbc:postgresql://<host>/<db>?sslmode=require`),
   `ML_DATABASE_USERNAME=fintrack_ml`, `ML_DATABASE_PASSWORD`; repository variable `ML_ENABLED=true`.
3. Run it once by hand (Actions → ML nightly → Run workflow). To get ML alerts for the past weeks too, run
   `java -jar target/ml-batch.jar score-anomaly --days=30` once locally with the same settings. Each job's result and quality figures are in
   `select job, status, metrics from ml_run order by started_at desc;`.

Forecasts need 14 days of spending on an account; ML alerts need 90. Locally:
`cd ml-batch && ./mvnw package && ML_DATABASE_URL=jdbc:postgresql://localhost:5433/fintrack ML_DATABASE_USERNAME=fintrack ML_DATABASE_PASSWORD=fintrack java -jar target/ml-batch.jar train`.
Each run takes about 3–5 minutes: roughly 100–150 of the 2,000 free monthly Actions minutes of a private repository (public repositories are free).

### What to expect
- **Cold starts:** after some idle minutes Vercel retires the function instance, and the next request starts
  the API again (1–3 s). The app shows your cached data immediately, with "Waking up the server…" if it takes long.
- **Limits of running inside a function:** requests and responses are capped at 4.5 MB, and the in-memory
  login rate limit counts per function instance. Vercel's Hobby plan is for personal, non-commercial use.
- **Neon usage:** health checks never touch the database. The hourly tick wakes Neon briefly, which
  stays well inside the free compute allowance for personal use. Check the Neon dashboard after the first month.

---

## Repository conventions
- One phase at a time (SPEC §11). Plan → approve → domain tests first → implement → full test run.
- Conventional commits (`feat:`, `fix:`, `test:`, `refactor:`, `docs:`).
- Schema changes only through new Flyway migrations. Never edit an applied one.
