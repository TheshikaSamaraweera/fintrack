# ADR 0004 — Summary snapshots, cross-module ports, and a movable local clock

Date: 2026-11-30 · Status: Accepted

## Context
Phase 2 adds goals, sweep-to-goal, week/month summaries, anomaly alerts and notifications. Three design
questions came up: how summaries stay fast but correct, how lower modules use goals without a dependency
cycle, and how to produce 60 days of realistic demo history without bypassing the domain code.

## Decisions
1. **Summaries are derived snapshots.** A week or month close writes a JSON snapshot to `period_summary`
   (one for all accounts and one per account for weeks). Reads use the snapshot once the period has ended and
   compute live before that; both go through the same `SummaryBuilder`, so a snapshot equals a live
   computation (tested). An expense change inside a closed week/month rebuilds the snapshots that contain its
   date, right after the day result is recomputed. Anomalies are *not* in the snapshot: their labels change, so
   they are attached when a summary is served.
2. **Ports owned by the lower module.** Module order is shared ← ledger ← accounts ← budgeting ← transactions ←
   insights ← goals ← notifications. Lower modules declare what they need and goals implements it:
   `accounts.GoalDirectory` (is this goal open? — for leftover targets, allocations to goals and `SWEEP_TO_GOAL`)
   and `insights.GoalProgressSource` (goal figures for the monthly summary). Goals reacts to lower modules only
   through events: `ledger.JournalPosted` (milestones, whatever moved the money) and `insights.DayClosed`
   (sweep prompts). Notifications only listen.
3. **Events stay synchronous.** As in Phase 1, listeners run inside the publishing transaction. Each unit is
   claimed once (`job_run` for closes and salary reminders, unique keys for milestones, alerts, suggestions,
   and a per-event `dedupe_key` for notifications), so retries and catch-ups can't duplicate anything, and a
   failure rolls back with the work that caused it.
4. **Week close is a `PeriodCloseStep`.** `closeWeek(user, weekStart)` runs after the week's last day closes,
   keyed `WEEK_CLOSE/<start>` and aligned to the user's week start. Time-based reminders (salary) run only from
   `JobRunner` (tick and lazy catch-up), not before every write, so recording the salary doesn't first trigger
   "did you receive it?".
5. **Demo data goes through the API with a movable clock.** The `local` profile's `Clock` is a
   `ShiftableClock` (system time + offset, chosen at runtime because AOT freezes profile conditions). The
   seeder moves it one day at a time and calls the real HTTP API, so closes, sweeps, alerts and snapshots are
   produced by production code. Tests use the same seeder with the test clock (`DemoDatasetTest` is the
   Phase 2 acceptance test). Production uses the plain system clock, which can't be moved.

## Consequences
- Rule-based alerts are written once at close and are not revised by later edits; summaries and day results are.
- `job_run.run_key` grew to 100 characters (`V10`) for keys like `<income source>:<yyyy-mm>`.
- Snapshot JSON is read back with Jackson into records; `@RegisterReflectionForBinding` covers the native image,
  and the CI smoke test reads a stored snapshot to prove it.
