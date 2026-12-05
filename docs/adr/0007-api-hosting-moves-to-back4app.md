# 0007. API hosting moves from Koyeb to Back4app

Date: 2026-12-05
Status: Accepted (amends ADR 0002)

## Context
ADR 0002 put the native API container on a Koyeb free instance, with Render's free plan as the fallback.
When the production deployment was first created (December 2026):
- Koyeb had joined Mistral AI and offered new accounts no way to create a service.
- Render's free web service required adding a payment card.
- Hugging Face Docker Spaces had become paid.
The owner has no payment card, so the host must be free without one.

## Decision
Run the API on a **Back4app Web Deployment free container** (0.25 CPU, 256 MB RAM, USA region, no card).
- Back4app builds from a GitHub branch. `deploy-api.yml` force-pushes an orphan branch `deploy` holding one
  `Dockerfile`: `FROM ghcr.io/<owner>/fintrack-api@sha256:…`, the digest it just smoke-tested. Back4app
  auto-deploys that branch, so it never runs an image CI did not test, and nothing native-compiles on Back4app.
- Port 8080 (the API listens on `${PORT:8080}`), health check `/actuator/health/liveness`.
- Neon moves next to it (AWS US East); a Singapore database would add ~200 ms to every query.

## Consequences
- Memory: the native image idles at ~85 MB and peaked at 145 MB under a burst of parallel requests in a
  256 MB container (tested locally with `docker run --memory=256m`). Little headroom for growth; watch it.
- The workflow needs `contents: write` to push `deploy`.
- Back4app is a smaller provider than Koyeb or Render. The image, env vars and Postgres URL are unchanged,
  so moving again (e.g. to Render once a card is available) is configuration only, as rule 14 intended.
