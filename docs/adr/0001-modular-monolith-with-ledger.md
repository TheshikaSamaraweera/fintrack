# ADR 0001 — Modular monolith with an immutable ledger

Date: 2026-11-24 · Status: Accepted

## Context
One developer, one user to start with, and a domain where correctness of money and dates matters
far more than scale. We still want clear boundaries so features (insights, goals, ML) can grow
without turning into a tangle.

## Decision
- One Spring Boot deployable organized as **Spring Modulith** modules under `com.fintrack`:
  `identity`, `profile`, `ledger`, `budgeting`, `accounts`, `transactions`, `goals`, `insights`,
  `notifications`, `shared`. Internals live in `internal` sub-packages; modules talk through
  public interfaces (e.g. `ProfileApi`) or application events. `ModularityTests` enforces this.
- Money movements are **journals of postings that sum to zero**. Balances are always derived.
  Journals are immutable; edits and deletes are reversals. (Implemented in Phase 1.)
- `Money` is `BigDecimal` scale 2, HALF_EVEN, serialized as a JSON string.
- "Today" is always computed in the user's IANA time zone from an injected `Clock`.

## Consequences
- Simple to run and deploy (one container), with boundaries that are checked by a test.
- Splitting a module into a service later is possible because no module reads another's tables.
- Derived balances cost a query. Summary tables (rebuildable) handle read performance.
