# ADR 0003 — Ledger writes: per-user lock, catch-up first, derived day results

Date: 2026-11-28 · Status: Accepted

## Context
Phase 1 adds money movements (income, allocations, transfers, expenses, sweeps). Three things must hold
on a host that sleeps and may run the hourly tick and a user's request at the same time:
balance checks ("pool covers this allocation") must not race, nothing may be posted into a month that
should already be closed, and day results must be right no matter when the close runs.

## Decisions
1. **One per-user write lock.** Every ledger write calls `PeriodApi.beginWrite(user, date)`, which takes
   `pg_advisory_xact_lock(user)` (blocking), runs the user's catch-up (`PeriodProcessor`), and returns the
   OPEN period for the date or `409 PERIOD_CLOSED`. The `JobRunner` uses the same key with
   `pg_try_advisory_xact_lock`, so a tick skips a user whose request is mid-write. The lock is
   transaction-scoped and re-entrant, so it works through a transaction-mode pooler and nests.
2. **Idempotency lives on the journal.** `journal(user_id, idempotency_key)` is unique with a request
   fingerprint. Callers look up a replay *after* taking the lock and *before* business checks, so a
   retried allocation returns its original result even though the pool is now empty.
3. **Invariants in two places.** `JournalCommand` rejects unbalanced journals in code; a deferred
   constraint trigger rejects them at commit, and update triggers make ledger rows immutable.
4. **Day results are derived and recomputable.** `day_result` is written at day close and recomputed
   synchronously (same transaction) when an expense on an ended day is added, edited or deleted.
   Reversals carry the original business date, so the original day is corrected in place.
5. **Module boundaries without cycles.** Dependencies run `ledger ← accounts ← budgeting ← transactions ←
   insights`. Day close lives in insights but is driven by budgeting through the `PeriodCloseStep`
   interface (dependency inversion). The account overview is served by insights for the same reason.
   `expense_detail` keeps copies of immutable journal facts so transactions never reads ledger tables.
6. **Native AOT is evaluated with the prod profile**, because AOT fixes `@Profile`/`@Conditional` at build
   time. Profile-dependent endpoints (manual month close) check the active profile at runtime instead.

## Consequences
- A user's writes are serialized. That is fine for a personal app and removes a class of race bugs.
- The first write after a long sleep pays for the catch-up (a few ms per missed day).
- Reports must exclude reversed journals and reversals (`LedgerService.netFlows`, `expense_detail.reversed_at`).
