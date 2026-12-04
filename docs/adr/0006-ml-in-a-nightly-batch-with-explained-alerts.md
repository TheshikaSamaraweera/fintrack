# ADR 0006 — ML in a nightly batch, per-day forecasts, and alerts that must explain themselves

Date: 2026-12-04 · Status: Accepted

## Context
Phase 4 adds an anomaly model, month-end forecasts and category suggestions. The API is a GraalVM native
image on a 512 MB free instance that sleeps when idle; ML libraries are reflection-heavy and training needs
memory and CPU the instance doesn't have. Users must be able to trust alerts, and money must stay exact.

## Decisions
1. **Train and score in `/ml-batch`, a plain JVM CLI run nightly by GitHub Actions.** It reads the database
   with plain JDBC and writes only ML tables and ML alert rows. Tribuo exists only there. The API reads
   results and does a few lines of arithmetic (Naive Bayes scoring, a sum of forecast days).
2. **Scoring happens in the batch, not the API.** Loading a one-class SVM in the API would bring Tribuo
   into the native image. The batch scores the last 3 ended days per user time zone, which covers users
   west of the run time and a missed night or two; the unique key makes re-runs harmless.
3. **An ML flag needs a plain-number explanation to become an alert** (≥ 1.5× the same-weekday median and
   at least 10% of the daily limit above it), worded exactly like rule alerts. "The model thinks it's odd"
   is not something a user can act on or argue with. Rule and ML alerts for the same day merge into one,
   so the ensemble is always a superset of the rule alerts.
4. **Per-day expected spend instead of one projected total.** The API adds the remaining days to what was
   really spent, so an expense entered at noon changes the projection immediately. Forecasts are
   display-only numbers rounded to cents; nothing derived from them is posted to the ledger.
5. **Train on the past, score the present.** Training skips the most recent 7 days (and the first week of
   history); a first version trained through yesterday learned the very spikes it then scored as normal and
   raised nothing on the demo data.
6. **Models are stored as Tribuo protobuf**, not Java serialization, with the feature scaling as JSON.
7. **A limited database role** (`docs/ml-batch-role.sql`) for the job's secret.

## Consequences
- Results are up to a day old; ML-only alerts reach the user on the next hourly tick or app open.
- The tokenizer and Naive Bayes formula exist twice (batch and API) and must stay identical; both have
  tests with the same cases.
- New accounts see forecasts after 14 days and ML alerts after 90; rules keep working from day 21.
