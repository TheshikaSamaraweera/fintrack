# 0007. API hosting moves from Koyeb to Render

Date: 2026-12-05
Status: Superseded by ADR 0008 (Render was never deployed: its free plan needs a card)

## Context
ADR 0002 put the native API container on a Koyeb free instance, with Render's free plan as the fallback.
Koyeb agreed to join Mistral AI in February 2026, and its free plan is closed to new accounts: a newly
created account shows no way to create a service. The production deployment had not been created yet.
Other card-free hosts were tried and rejected (December 2026): Hugging Face Docker Spaces became paid, and
Back4app's free container only gets a temporary URL that expires after 60 minutes. Render's free plan
needs a payment card on file (a $1 verification hold; the free service is not charged), so the owner
uses a virtual debit card for it.

## Decision
Run the API on a **Render free web service** built from the existing GHCR image
(`ghcr.io/<owner>/fintrack-api`), in Virginia (US East), next to the Neon database (AWS us-east-1).
- Render sets `PORT`; the API already listens on `${PORT:8080}`, so the image is unchanged.
- Health check path: `/actuator/health/liveness` (still never touches the database).
- `deploy-api.yml` calls the service's deploy hook (`RENDER_DEPLOY_HOOK_URL` secret) with
  `imgURL` set to the image tagged with the commit SHA, so Render deploys exactly what was smoke-tested.

## Consequences
- Free instances stop after 15 minutes without traffic, earlier than Koyeb's hour. Cold starts are already
  handled (lazy catch-up, hourly tick, "Waking up the server…" with retries and the persisted query cache).
  The hourly cron tick wakes it once an hour; it does not keep it awake.
- Free web services share 750 instance hours a month per workspace, so other free services in the same
  workspace count against it.
- Moving hosts needed only configuration (README, workflow step, `vercel.json` target), as rule 14 intended.
