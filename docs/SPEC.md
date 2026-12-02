# Personal Finance Tracker — Product & Technical Specification

Version 1.0. Audience: Claude Code and the developer. Read with `/CLAUDE.md`.

---

## 1. Product summary

A user records monthly income in a **profile** (main pool) and allocates money into **accounts** (Personal, Family, Fixed Deposit, etc.). Inside a spending account the user sets a **fixed daily limit** and logs expenses. Each day closes with a **saved** or **exceeded** result. Savings stay in the account balance and never increase the next day's limit; overspending reduces the account balance and never decreases the next day's limit. The app produces daily, weekly, and monthly summaries and visualizations, flags spending that is unusual compared to the user's own patterns, and drives saving toward **goals** ("achievements") such as "Buy bike."

Delivered as a **mobile-first PWA** backed by a REST API.

---

## 2. Glossary

| Term | Meaning |
|---|---|
| Main pool | The profile-level money: income received minus allocations to accounts and goals. |
| Account | A user-created envelope (Personal, Family, FD…) with a type. |
| Period | One calendar month per user (in the user's time zone). Status `OPEN` or `CLOSED`. |
| Allocation | A transfer from the main pool to an account (or goal) within a period. |
| Daily limit | Fixed amount the user intends to spend per day from a spending account. |
| Day result | `limit − spent` for one account on one business date. Positive = saved, negative = exceeded. |
| Business date | The calendar date in the user's time zone when something happened. |
| Journal | One atomic money movement, made of 2+ postings that sum to zero. |
| Posting | A signed amount against one ledger account. |
| Goal | An achievement target (e.g. "Laptop", 250,000) funded by contributions. |

---

## 3. Roles & scope

- Single user per data set in v1 (one login sees only their own data).
- Multi-member family sharing is Phase 5 (§11). Design tables so a `household_id` can be added later without rewriting the ledger.
- Currency: one currency per user, chosen at onboarding (ISO 4217 code). No multi-currency in v1.

---

## 4. Functional requirements

### 4.1 Identity
- Register with email + password; login; logout; refresh token.
- Passwords hashed with BCrypt (or Argon2).
- Access token: JWT, 15 minutes. Refresh token: opaque, stored hashed in DB, 30 days, rotated on use, sent as `HttpOnly; Secure; SameSite=Strict; Path=/api/v1/auth` cookie. This works because the frontend reaches the API through a same-origin Vercel rewrite (§14).
- *Clarified in Phase 0:* registering also logs the user in (returns tokens). Emails are case-insensitive. Login failures return the same `401` for unknown email and wrong password. A rotated refresh token presented again **more than 30 s** after rotation is treated as theft and revokes all of the user's refresh tokens. Within 30 s it is just rejected, to tolerate two tabs refreshing at once. Credential endpoints are rate-limited per client IP (default 10/min → `429 RATE_LIMITED`). The access token is kept in memory only on the client.

### 4.2 Profile & onboarding
- Fields: display name, currency, IANA time zone, week start day (default Monday), locale.
- Onboarding wizard (first login): currency → time zone (pre-filled from browser) → first income source → first accounts with allocations → optional daily limit.
- *Clarified in Phase 0:* `GET /profile` returns `{"onboarded": false, …nulls}` until onboarding is done. `POST /profile/onboarding` is an idempotent upsert. `PUT /profile` before onboarding → `404 NOT_FOUND`. Time zones must be IANA region IDs (`Asia/Colombo`, `UTC`); fixed offsets like `+05:30` are rejected. Currency is validated as ISO 4217 and upper-cased.

### 4.3 Income
- Income source: name, type (`SALARY`, `FREELANCE`, `RENTAL`, `OTHER`), expected amount, recurrence (`MONTHLY` on day N, or `ONE_TIME`).
- **Record income received**: amount, date, source. Creates a journal `INCOME → MAIN_POOL`.
- Recurring income does **not** post automatically. On the expected day, create an in-app reminder "Did you receive your salary?" with one-tap confirm (amount editable).
- *Clarified in Phase 1:* the income date defaults to today and can't be in the future. Income sources are never hard-deleted (`DELETE` deactivates them; past journals keep pointing at them). The "Did you receive your salary?" reminder needs the notification center and ships in Phase 2.


### 4.4 Periods
- A period is opened automatically for the current month on first activity, and at the start of each month by a scheduler (per user time zone).
- Only one `OPEN` period per user for the current month. Previous months are closed by month close (§4.9).
- Transactions dated in a `CLOSED` period are rejected (`409 PERIOD_CLOSED`).
- *Clarified in Phase 1:* the first period opens on the first activity after onboarding, for the month of that day. Months before it don't exist, so writes dated there are `409 PERIOD_CLOSED`. Every ledger write takes a per-user Postgres advisory lock and runs the catch-up (day/month closes) first, so it never posts into a month that should already be closed. The non-prod manual close may close the current month early; no new period opens until the next month starts.


### 4.5 Accounts
- Fields: name, type (`SPENDING`, `FAMILY`, `SAVINGS`, `FIXED_DEPOSIT`), color, icon, sort order, leftover policy (§4.9), archived flag.
- `SPENDING` and `FAMILY` support daily limits and anomaly tracking.
- `FIXED_DEPOSIT` extra fields: principal, interest rate (% p.a.), start date, maturity date, auto-renew flag. Phase 3.
- *Clarified in Phase 3:* fixed deposit terms are required (`fd {principal, ratePct, startDate, maturityDate, autoRenew}`) for `FIXED_DEPOSIT` accounts and rejected for other types; maturity must be after the start; the rate is 0–100 with at most 2 decimals. Accounts return `fd` with display-only figures: `termDays`, `expectedInterest` (simple interest, actual/365, half-even to cents), `maturityValue`, `daysToMaturity` (never negative). Nothing posts automatically at maturity, whatever `autoRenew` says; the user records interest or moves the money. The "FD maturity in 7 days" notification fires once per account and maturity date, from 7 days before until the maturity day.
- **Create / edit**: name, color, icon, type (type is editable only if the account has no postings).
- **Delete**: if the account has no postings → hard delete. Otherwise → archive, which is allowed only when balance is zero (`409 ACCOUNT_NOT_EMPTY` otherwise; the UI offers "transfer remaining balance first").
- **Transfer** between accounts, or account ↔ main pool, at any time (journal type `TRANSFER`).
- *Clarified in Phase 1:* account names are unique per user among active accounts (case-insensitive). Archived accounts accept no new money (`404`). Archiving or deleting an account resets other accounts that sweep into it to `CARRY_FORWARD`. Transfers can't take the source below zero: `422 INSUFFICIENT_POOL` from the pool, `422 INSUFFICIENT_BALANCE` from an account (only expenses may drive a balance negative). Daily limits are only for `SPENDING`/`FAMILY` accounts; `PUT …/daily-limit {"amount": null}` removes the limit from today; changing it twice on one day keeps the last amount for that day.


### 4.6 Allocations
- Allocate from the main pool to an account or goal for the current period. Journal `MAIN_POOL → ACCOUNT`.
- Allocation cannot exceed the main pool balance (`422 INSUFFICIENT_POOL`).
- **Allocation templates** (Phase 3): a saved set of `{account, amount}` the user can apply in one tap after income is recorded.
- *Clarified in Phase 3:* `GET/POST /allocation-templates`, `PUT/DELETE /allocation-templates/{id}` with `{name, lines: [{toType: ACCOUNT|GOAL, toId, amount}]}` (1–20 lines, each target once, names unique per user, at most 20 templates). `POST /allocation-templates/{id}/apply {amounts?}` posts one `ALLOCATION` per line in one transaction: all or nothing. `amounts` (one per line, `"0"` skips a line) overrides the saved amounts once. A total above the pool is `422 INSUFFICIENT_POOL`; a line whose account was archived or goal closed is `400` naming `lines[i].toId`. One `Idempotency-Key` covers the whole apply (each line uses a key derived from it), so a retry replays every line and the same key with other amounts is `409 DUPLICATE_REQUEST`.
- *Clarified in Phase 1:* allocating to a goal (`toType: GOAL`) arrives with goals in Phase 2; Phase 1 returns `400` for it.


### 4.7 Expenses (transactions)
- Fields: account, amount (> 0), category, note (optional, ≤ 200 chars), occurred_at (defaults to now), excluded-from-daily-limit flag (for one-off planned purchases and recurring bills).
- Creates a journal `ACCOUNT → EXPENSE:{category}`.
- An expense **may** make an account balance negative. Allow it, but show a warning and include it in the runway check.
- **Edit** = reversal journal + new journal, linked via `reversal_of` / `replaces`.
- **Delete** = reversal journal.
- After any create/edit/delete on a past date in the open period, recompute that day's result and any affected summaries.
- **Quick-add** target: amount → category (last-used categories first) → save, in under 3 seconds.
- *Clarified in Phase 1:* `occurredAt` may be up to 5 minutes ahead of the server clock (phone clock skew; it's clamped to now); later is `400`. Amounts with more than 2 decimals are rejected, never rounded. An edit returns the replacement expense, which has a **new id** (`replaces` = old id); both the old and the new date's months must be open. A reversal is dated on the original's business date and period, so the original day's result is corrected in place. An archived category can be kept on an edited expense but not chosen for a new one.


### 4.8 Daily limit & day results
**Rule set (core requirement):**
1. `DailyLimitRule { accountId, amount, effectiveFrom }`. Changing the limit creates a new rule effective from today. Past days keep the limit that was in force.
2. `spent(day)` = sum of non-excluded expenses on that account with that business date.
3. `result(day) = limit − spent(day)`.
   - `result > 0` → **SAVED**. The amount remains in the account balance. It is **not** added to the next day's limit.
   - `result < 0` → **EXCEEDED**. The overspend has already reduced the account balance. It is **not** subtracted from the next day's limit.
   - `result = 0` → **ON_TARGET**.
4. Next day's limit is always the rule amount. Never adjusted.
5. Day close runs at the user's local midnight (scheduler, §7.3). It persists a `day_result` row. Day results are **derived data**: they can be recomputed from postings at any time.

**Account header values (top of account screen):**
| Value | Definition |
|---|---|
| Opening amount | Balance carried into the period + allocations into the account this period. |
| Spent this period | Sum of expenses this period. |
| Balance | Current derived balance. |
| Days left | Days remaining in the period including today. |
| Today's limit / spent / remaining | From the active rule and today's expenses. |
| Net saved this period | Sum of day results so far (positive or negative). |
| Safe to spend per day | `balance ÷ days left` (informational). |

**Runway check:** if `balance < daysLeft × dailyLimit`, show a warning: "At your daily limit, this account runs out on {date}." Projected run-out date = today + floor(balance ÷ dailyLimit) days.

**Worked example (must be a test case):** account opening 50,000; limit 1,500.
| Day | Spent | Result | Next-day limit | Balance |
|---|---|---|---|---|
| 1 | 1,200 | +300 SAVED | 1,500 | 48,800 |
| 2 | 2,000 | −500 EXCEEDED | 1,500 | 46,800 |
| 3 | 900 | +600 SAVED | 1,500 | 45,900 |
Net saved after day 3 = +400.

*Clarified in Phase 1:*
- `day_result` rows exist only for days with a limit in force on that account; a day with no spending is SAVED for the full limit. Today is never a day result: the overview shows today's live spend/remaining, and "net saved this period" sums closed days only.
- Account overview (`GET /accounts/{id}/overview`): `openingAmount` = balance through the day before the period + net allocations this period; `spentThisPeriod` includes excluded expenses; `today.spent` counts only non-excluded ones; `safeToSpendPerDay` is never negative; `runway` is null unless the warning applies.


### 4.9 Month close
- Runs at the user's local midnight after the last day of the month (and can be triggered manually from settings for testing in non-prod).
- Steps: close last day → for each account apply **leftover policy** → generate month summary → mark period `CLOSED` → open next period.
- Leftover policies (per account): `CARRY_FORWARD` (default), `SWEEP_TO_POOL`, `SWEEP_TO_ACCOUNT {targetAccountId}`, `SWEEP_TO_GOAL {goalId}`. Sweeps are `TRANSFER` journals dated the last day of the closing month.
- Negative balances are always carried forward (never swept).
- Must be idempotent: re-running month close for a closed period does nothing.
- *Clarified in Phase 1:* balances are snapshotted before sweeping, so each account sweeps only its own leftover (money swept *into* an account during the same close stays there). A sweep whose target account is missing or archived is skipped (the money carries forward). `SWEEP_TO_GOAL` arrives with goals in Phase 2. Several missed months are closed oldest first in one catch-up. Sweeps use journal type `SWEEP` (not `TRANSFER`) so reports can tell them apart.
- *Clarified in Phase 2:* `SWEEP_TO_GOAL` moves the leftover into the goal in `leftoverTargetId`; an archived or deleted goal means the money carries forward. Allocating from the pool to a goal (`POST /allocations` with `toType: GOAL`) is an `ALLOCATION` journal and counts in "allocated this month".


### 4.10 Summaries & visualizations
**Daily (account):** progress ring (spent vs limit), category breakdown, result badge (SAVED/EXCEEDED with amount, text + icon, not color only).

**Weekly (per user, per account):** generated at week close (user's week start).
- 7-day bar chart: spent per day with a horizontal daily-limit line.
- Net saved/exceeded for the week, count of saved vs exceeded days.
- Top 3 categories with change vs 4-week average.
- Anomalies of the week (§4.11).

**Monthly:**
- Allocation vs actual per account (grouped bar).
- Category donut.
- **Calendar heatmap**: each day colored by result (saved = green scale, exceeded = red scale, no limit = grey), with a numeric label on tap.
- Month-over-month spend trend (last 6 months, line).
- Best day / worst day.
- Goal progress section.
- Total income, total allocated, total spent, total saved, net change in main pool.

Summaries are stored as JSON snapshots in `period_summary` at close time so they render instantly; the "current week/month so far" view is computed live.

*Clarified in Phase 2:*
- A week closes after its last day closes (the user's week start; job key `WEEK_CLOSE/<first day>`). The first week is the one containing the day the first period opened. If the week start setting changes, the next week may overlap the last closed one.
- Snapshots: one for all accounts and one per open account (weeks), one per user (months). A closed period is served from its snapshot; an expense edit inside a closed week/month rebuilds the affected snapshots. Anomalies are attached when served, not stored in the snapshot.
- Weekly "top 3 categories" include all expenses; the change is vs the 4 previous weeks' average (`null` when that average is 0). Day bars use limit-counting spend.
- Monthly totals: *income* and *allocated* are main-pool flows; *spent* is all expenses; *saved* is the sum of closed day results (saved minus exceeded) on accounts with a limit; *goal contributions* is the net moved into goals; *pool change* is the main pool balance at month end minus at the start. Best/worst day are the highest/lowest closed day result across accounts.
- Heatmap (per account): each day is `SAVED`, `EXCEEDED`, `ON_TARGET`, `NO_LIMIT`, `TODAY` or `FUTURE`, with an intensity 0–4 by |result| ÷ limit (≤25/50/75%/more). Cells also show `+`/`−`.

### 4.11 Overspend detection (rule-based, Phase 2)
Computed at day close for `SPENDING` and `FAMILY` accounts.
- **Learning gate:** an account needs ≥ 21 days with at least one expense before alerts are produced. Before that, the UI shows "Learning your pattern ({n}/21 days)."
- **Daily category check:** for category `c` on weekday `w`, take daily totals for `c` on the last 8 occurrences of weekday `w` (zeros included). `median`, `MAD = median(|x − median|)`. Flag if all hold:
  - `today > median + 3 × max(MAD, 0.1 × median)`
  - `today ≥ 1.5 × median`
  - `today − median ≥ minAbsolute` (configurable, default = 10% of the daily limit) to avoid trivial alerts.
- **Weekly category check:** week total for `c` vs average of the previous 4 weeks. Flag if > 30% higher and the difference ≥ `minAbsolute × 3`.
- **Alert text** is always specific and generated from the numbers, e.g.:
  - "Food on Saturday was 2,100 — 2.6× your usual Saturday (≈ 800)."
  - "Transport this week is 40% higher than your 4-week average (3,500 vs 2,500)."
- **Feedback:** each alert has "Expected" and "One-time" buttons. Stored as labels on the alert. "One-time" expenses are excluded from future baselines. Labels feed the ML phase.
- *Clarified in Phase 2:*
  - Only expenses that count toward the daily limit are used (rent and bills marked "exclude" are ignored). Accounts without a limit on that day skip the checks (`minAbsolute` needs a limit).
  - The learning gate counts days with at least one such expense, up to the checked day.
  - History only goes back to the account's first such expense; the daily check needs ≥ 3 earlier occurrences of the weekday, the weekly check ≥ 2 earlier weeks (the message says "your N-week average"). With a baseline of 0 the message says "usually nothing".
  - The sensitivity multiplier (Low/Normal/High = 4/3/2.5) applies to the daily check; the weekly check always uses 30%.
  - "One-time" on a daily alert drops that day (for that category) from later daily and weekly baselines; on a weekly alert it drops that week. Labels can be cleared.
  - Alerts are written once at day/week close and are not revised by later edits.

### 4.12 Goals (achievements)
- Fields: name, image (icon from a preset set in v1; upload later), target amount, optional target date, priority (integer rank), status (`ACTIVE`, `ACHIEVED`, `ARCHIVED`).
- **Contribute** from any account or the main pool: journal `SOURCE → GOAL:{id}`. **Withdraw** back to an account or pool: journal `GOAL → TARGET`.
- Derived values:
  - `saved` = goal ledger balance; `remaining = max(target − saved, 0)`; `progress% = saved ÷ target`.
  - If target date set: `requiredPerMonth = remaining ÷ monthsLeft` (months rounded up, min 1) and `requiredPerDay = remaining ÷ daysLeft`.
  - `pace` = average daily contribution over the last 30 days. `projectedDate = today + remaining ÷ pace` (or "not enough data" if pace = 0).
  - Status line: "On track", "Behind by N days", or "Ahead by N days" vs target date.
- **Milestones:** events at 25/50/75/100%. 100% sets status `ACHIEVED` and shows a celebration screen.
- **Sweep-to-goal prompt:** after day close, if a day result is SAVED, create a pending suggestion "You saved {x} yesterday. Move it to {top-priority goal}?" with Accept / Change goal / Dismiss. Accepting creates the contribution. Suggestions expire after 3 days.
- **Impact hint** on the quick-add sheet (optional, Phase 2): "This purchase delays {goal} by ~N days" based on pace.
- *Clarified in Phase 2:*
  - `pace` is the **net** amount moved into the goal (contributions, allocations, sweeps, minus withdrawals) over the last 30 days including today, ÷ 30, never below 0. `projectedDate = today + ⌈remaining × 30 ÷ net⌉` (exact, not from a rounded pace). Status line: "On track" when the projection equals the target date, otherwise "Ahead/Behind by N days"; without a target date, "No target date"; without pace, "Not enough data yet". `progress%` is floored and capped at 100.
  - `monthsLeft` = whole calendar months to the target date, rounded up, at least 1; `daysLeft` at least 1.
  - Contributions/withdrawals take an `Idempotency-Key`. The source can't go below zero (`INSUFFICIENT_POOL` / `INSUFFICIENT_BALANCE`); a withdrawal is at most what's saved.
  - Milestones fire once per goal and percent, whatever moved the money (including sweeps and allocations), and never again after dipping below. Reaching 100% sets `ACHIEVED`; raising the target above the saved amount sets it back to `ACTIVE` (reached milestones stay).
  - Deleting: a never-used goal is deleted; a used goal with 0 saved is archived; money still in it → `409 GOAL_NOT_EMPTY`.
  - Priorities: `PUT /goals/priorities {goalIds}` lists every open goal once, highest first. New goals go last.
  - Sweep prompts are created at the first close of a SAVED day for the top-priority `ACTIVE` goal, for `min(result, account balance)`; none if there is no active goal. They expire after `day + 3`. Accepting moves the amount from the account (a `GOAL_CONTRIBUTION` dated today); accepting twice returns the first result; a dismissed or expired prompt is `409 SUGGESTION_NOT_PENDING`. A catch-up never creates prompts that would already be expired.
  - Impact hint: `⌈amount × 30 ÷ net contributed in the last 30 days⌉` days for the top-priority active goal; hidden without pace.

### 4.13 Streaks (Phase 3)
- Per account: consecutive days with result ≥ 0. Track current and best streak. Breaking a streak shows a neutral message, never a punishing one.
- *Clarified in Phase 3:* only closed days count (today is live). A day with no limit has no result, so it neither extends nor breaks a streak. Streaks are derived from `day_result` on read (no `streak` table), so an edit to a past day updates them at once. `GET /accounts/{id}/overview` adds `streak {current, best, currentSince, brokenOn}` (null for accounts without daily limits) and `GET /streaks` lists every active spending/family account. After a break the UI says "New streak starts today".

### 4.14 Recurring expenses (Phase 3)
- Rent, EMI, subscriptions: amount, account, category, day of month, active flag.
- On the due day, create a pending confirmation (not auto-posted). Confirmed recurring expenses are marked excluded-from-daily-limit.
- Account header shows "Reserved for upcoming bills this month."
- *Clarified in Phase 3:*
  - `GET/POST /recurring-expenses`, `PUT/DELETE /recurring-expenses/{id}` with `{name, accountId, categoryId, amount, dayOfMonth 1–31, active}`. Day 29–31 falls on the last day of shorter months. A bill created after this month's due day starts next month (`nextDueDate`). At most 50 bills.
  - The job runner (tick and lazy catch-up) creates a `PENDING` due once per bill and due date, for the current month only, skipping paused bills and archived accounts, and notifies `BILL_DUE`.
  - `GET /recurring-dues?status=PENDING|CONFIRMED|SKIPPED|MISSED|ALL` (default `PENDING`). `POST /recurring-dues/{id}/confirm {amount?}` (with `Idempotency-Key`) records an expense with the bill's account, category and name as note, excluded from the daily limit, dated on the due date (now if it is today); it returns that expense. Confirming again returns the same expense. `POST /recurring-dues/{id}/skip`. Acting on a skipped or missed due is `409 DUE_NOT_PENDING`. Month close marks the month's unanswered dues `MISSED`.
  - `reservedForBills` on the overview is the sum of active bills due this month that aren't confirmed, skipped or missed yet. It is information only: it doesn't change the balance, runway or safe-to-spend.

### 4.15 Notifications
- Phase 2: in-app notification center (list with unread count).
- Phase 3: Web Push via the PWA service worker (works on Android and on iOS 16.4+ when installed to the home screen).
- Time-based notifications are sent by the hourly job tick (§7.3), so they arrive within the hour after their scheduled time; reminder times are chosen in whole hours.
- Types: evening log reminder (configurable hour), 80% of daily limit reached, daily limit exceeded, weekly summary ready, monthly summary ready, anomaly alert, goal milestone, salary-expected reminder, FD maturity in 7 days.
- *Clarified in Phase 2:* in-app types are `LIMIT_NEAR` (today's limit spend ≥ 80%), `LIMIT_EXCEEDED` (> 100%), `WEEKLY_SUMMARY`, `MONTHLY_SUMMARY`, `ANOMALY`, `GOAL_MILESTONE`, `SALARY_EXPECTED`. Each has a de-duplication key (e.g. per account and day for limits), so it appears once. The salary reminder fires from the job runner (tick or lazy catch-up) on or after a monthly source's day (clamped to the month length) when nothing from that source was recorded that month, once per source and month; sources created after that day wait for next month. The evening log reminder and notification preferences move to Phase 3 with Web Push. `GET /notifications` returns `{items, unreadCount, nextCursor}`, newest first.
- *Clarified in Phase 3:*
  - New types `EVENING_REMINDER`, `BILL_DUE`, `FD_MATURITY`. Every notification is in-app; push is sent for the types in the user's settings.
  - Evening reminder: once per day, at or after the chosen local hour (default 20:00, can be off), only if no expense was logged that day and the user has an account. It links to `/?add=1`, which opens quick-add.
  - Web Push: `GET /push/config {enabled, publicKey}`, `POST /push-subscriptions` (the browser's `PushSubscription.toJSON()`), `DELETE /push-subscriptions {endpoint}`, `POST /push/test`. Endpoints must be HTTPS on a known push service (FCM, Mozilla, Apple, Windows); others are `400`. One row per endpoint (re-subscribing replaces it), at most 10 devices per user. Push is sent after the transaction commits; `404`/`410` from the push service deletes the subscription; a failed push never fails the action. No VAPID keys = push off, in-app unaffected.
  - `GET/PUT /notification-settings {eveningHour: 0–23|null, pushTypes: [...]}`; the response adds `devices`.

### 4.16 Export (Phase 3)
- CSV export of transactions for a date range.
- Monthly report as PDF: a print-optimized monthly report page (`@media print` styles) that the user saves with the browser's "Save as PDF". No server-side PDF library (keeps the native image small and the free instance's CPU free).
- *Clarified in Phase 3:* `GET /export/transactions.csv?from&to` (1–366 days) exports expenses (the "transactions" of §4.7): `date,time,account,category,amount,note,excluded_from_limit,id`, oldest first, in the user's time zone, UTF-8 with BOM. Edited expenses appear once in their latest form; deleted ones are left out. Text cells starting with `= + - @`, tab or CR get a leading `'` (CSV injection). The monthly report is the PWA page `/reports/{yyyy-mm}`; `GET /export/monthly-report.pdf` is dropped.

### 4.17 Settings
Profile fields, categories (CRUD, with archive instead of delete if used), leftover policies, notification preferences, evening reminder time, anomaly sensitivity (Low/Normal/High → multiplier 4/3/2.5), data export, delete account (hard delete of all user data after password confirmation).
*Clarified in Phase 2:* `anomalySensitivity` is a profile field (`LOW`/`NORMAL`/`HIGH`, default `NORMAL`); omitting it on `PUT /profile` keeps the current value.
*Clarified in Phase 3:* notification preferences and the evening reminder hour live in `/notification-settings` (above), not in the profile.

### 4.18 Default categories (seeded per user, editable)
Food, Groceries, Transport, Fuel, Bills & Utilities, Rent, Shopping, Health, Entertainment, Education, Family, Gifts, Personal Care, Travel, Other.
*Clarified in Phase 1:* seeded once, when onboarding is first submitted (each with an icon). `GET /categories` returns `recentUses` (non-deleted expenses in the last 90 days) so quick-add can show the most-used first. Category names are unique per user among active categories.


---

## 5. Domain model & data

### 5.1 Ledger design
- `ledger_account(id, user_id, kind, ref_id, name)` where `kind ∈ {MAIN_POOL, INCOME, ACCOUNT, EXPENSE, GOAL}` and `ref_id` points to the income source / account / category / goal.
- `journal(id, user_id, type, business_date, occurred_at, description, period_id, reversal_of, replaces, idempotency_key, created_at)`
  - `type ∈ {INCOME, ALLOCATION, EXPENSE, TRANSFER, GOAL_CONTRIBUTION, GOAL_WITHDRAWAL, SWEEP, REVERSAL}`
  - unique `(user_id, idempotency_key)` when key present.
- `posting(id, journal_id, ledger_account_id, amount NUMERIC(19,2))`. Sign convention: **positive = money into that ledger account**, negative = out. Sum per journal = 0 (DB check via deferred constraint trigger, plus domain check).
- Balance of a ledger account = `SUM(posting.amount)`.
- Expense metadata (category, note, excluded flag) lives in `expense_detail(journal_id, account_id, category_id, note, excluded_from_limit)`.
- Reversed journals are excluded from reports by joining against `reversal_of`.
- *Clarified in Phase 1:* the database enforces the invariant too: a deferred constraint trigger rejects any journal whose postings don't sum to zero (or has < 2 postings) at commit, triggers reject `UPDATE` on `journal`/`posting`, and a unique index allows at most one reversal per journal. `ledger_account.ref_id` is the nil UUID for `MAIN_POOL` (no `name` column; names live in the owning modules). `expense_detail` also copies the journal's `user_id`, `amount`, `business_date`, `occurred_at` and `replaces`, and has `reversed_at`, so the transactions module answers spending queries from its own table without reading ledger tables.

### 5.2 Tables (Flyway)
```
app_user(id uuid pk, email unique, password_hash, created_at)
refresh_token(id, user_id, token_hash, expires_at, revoked_at)
profile(user_id pk, display_name, currency char(3), time_zone, week_start, locale)
income_source(id, user_id, name, type, expected_amount, recurrence, day_of_month, active)
period(id, user_id, year_month, status, opened_at, closed_at, unique(user_id, year_month))
account(id, user_id, name, type, color, icon, sort_order, leftover_policy, leftover_target_id, archived, created_at)
fd_details(account_id pk, principal, interest_rate, start_date, maturity_date, auto_renew)
category(id, user_id, name, icon, archived)
daily_limit_rule(id, account_id, amount, effective_from)
ledger_account(...), journal(...), posting(...), expense_detail(...)
day_result(account_id, business_date, limit_amount, spent, result, status, computed_at, pk(account_id, business_date))
goal(id, user_id, name, icon, target_amount, target_date, priority, status, achieved_at)
goal_milestone(goal_id, percent, reached_at)
sweep_suggestion(id, user_id, account_id, goal_id, amount, business_date, status, expires_at)
anomaly_alert(id, user_id, account_id, category_id, scope DAY|WEEK, business_date, observed, baseline, ratio, message, label NULL|EXPECTED|ONE_TIME, created_at)
period_summary(id, user_id, scope DAY|WEEK|MONTH, account_id NULL, start_date, end_date, payload jsonb, created_at)
notification(id, user_id, type, title, body, payload jsonb, read_at, created_at)
recurring_expense(...)            -- Phase 3
allocation_template(...)          -- Phase 3
streak(account_id pk, current, best, updated_at)  -- Phase 3
job_run(job, user_id, run_key, completed_at, pk(job, user_id, run_key))  -- idempotency for schedulers
```
Indexes: `posting(ledger_account_id)`, `journal(user_id, business_date)`, `expense_detail(account_id, category_id)`, `day_result(account_id, business_date)`.

---

## 6. REST API

Base path `/api/v1`. JSON. Amounts as strings. Dates `YYYY-MM-DD`, timestamps ISO-8601 with offset. Errors as RFC 7807 with `code`. List endpoints use cursor pagination (`?limit=&cursor=`).

| Area | Endpoints |
|---|---|
| Auth | `POST /auth/register`, `POST /auth/login`, `POST /auth/refresh`, `POST /auth/logout` |
| Profile | `GET/PUT /profile`, `POST /profile/onboarding` |
| Income | `GET/POST /income-sources`, `PUT/DELETE /income-sources/{id}`, `POST /incomes` (record received) |
| Pool | `GET /pool` (balance, income this period, allocated this period) |
| Periods | `GET /periods/current`, `GET /periods/{yyyy-mm}`, `POST /periods/{yyyy-mm}/close` (non-prod only) |
| Accounts | `GET/POST /accounts`, `GET/PUT/DELETE /accounts/{id}`, `GET /accounts/{id}/overview` (header values §4.8) |
| Allocations | `POST /allocations` `{toType: ACCOUNT\|GOAL, toId, amount}` |
| Transfers | `POST /transfers` `{from, to, amount, note}` |
| Daily limit | `GET/PUT /accounts/{id}/daily-limit` |
| Expenses | `GET /accounts/{id}/expenses?from&to&category`, `POST /expenses`, `PUT /expenses/{journalId}`, `DELETE /expenses/{journalId}` |
| Day results | `GET /accounts/{id}/day-results?from&to` |
| Categories | `GET/POST /categories`, `PUT/DELETE /categories/{id}` |
| Goals | `GET/POST /goals`, `GET/PUT/DELETE /goals/{id}`, `POST /goals/{id}/contributions`, `POST /goals/{id}/withdrawals`, `PUT /goals/priorities` |
| Sweeps | `GET /sweep-suggestions`, `POST /sweep-suggestions/{id}/accept`, `POST /sweep-suggestions/{id}/dismiss` |
| Insights | `GET /insights/daily?date&accountId`, `GET /insights/weekly?weekStart&accountId`, `GET /insights/monthly?month`, `GET /insights/heatmap?month&accountId`, `GET /insights/anomalies?from&to`, `POST /insights/anomalies/{id}/label` |
| Notifications | `GET /notifications`, `POST /notifications/{id}/read`, `POST /notifications/read-all`, `POST /push-subscriptions` (Phase 3) |
| Export | `GET /export/transactions.csv?from&to`, `GET /export/monthly-report.pdf?month` (Phase 3) |

OpenAPI: generate with springdoc-openapi; frontend types generated from the OpenAPI spec (`openapi-typescript`).

Stable error codes: `VALIDATION_FAILED`, `NOT_FOUND`, `PERIOD_CLOSED`, `INSUFFICIENT_POOL`, `INSUFFICIENT_BALANCE`, `ACCOUNT_NOT_EMPTY`, `ACCOUNT_TYPE_LOCKED`, `DUPLICATE_REQUEST`, `UNAUTHORIZED`, `FORBIDDEN`, `EMAIL_TAKEN`, `RATE_LIMITED`, `INTERNAL_ERROR`. `VALIDATION_FAILED` responses carry an `errors` object of `field → message`.

*Clarified in Phase 1:*
- **Idempotency-Key** (on `POST /incomes`, `/allocations`, `/transfers`, `/expenses`, and `PUT /expenses/{id}`): a retry with the same key and body returns the original result (same status); the same key with a different body is `409 DUPLICATE_REQUEST`. Keys are per user, ≤ 100 characters.
- Transfers: `from`/`to` are `"pool"` or an account id. Movement responses: `{journalId, type, amount, businessDate, from, to}`.
- Expense list: `{items, nextCursor}`, newest first (keyset on `occurredAt`, id). Also `GET /expenses/{id}`.
- `GET /accounts/{id}/day-results` returns closed days only (default: current month; max 366 days).
- Phase 1 adds `GET /insights/category-breakdown?month&accountId` (spend per category, largest first) for the monthly donut; the full `/insights/monthly` arrives in Phase 2.
- All Phase 1 endpoints need a completed onboarding (`404` otherwise).

*Clarified in Phase 2:*
- New error codes `GOAL_NOT_EMPTY` (409) and `SUGGESTION_NOT_PENDING` (409).
- `GET /goals/{id}` returns `{goal, milestones, history}` (history: the last 50 movements, newest first, with a `counterparty` of `"pool"`, an account id or `"goal:{id}"`). `GET /goals?includeArchived`.
- `POST /sweep-suggestions/{id}/accept` takes an optional `{goalId}` ("Change goal").
- `GET /insights/weekly?weekStart&accountId` → `{summary, closed, anomalies}`; `weekStart` is aligned to the user's week start (default: this week). `GET /insights/monthly?month` → `{summary, closed}`. `GET /insights/heatmap?month&accountId` (account required). `GET /insights/daily?date&accountId`. `GET /insights/anomalies?from&to&accountId` (default last 30 days, newest first). `POST /insights/anomalies/{id}/label {label: EXPECTED|ONE_TIME|null}`.
- `GET /accounts/{id}/overview` adds `learning {days, required, ready}` for accounts that support daily limits.

*Clarified in Phase 3:*
- New endpoints: allocation templates (§4.6), recurring bills and dues (§4.14), `GET /streaks` (§4.13), push config/subscriptions/test and notification settings (§4.15), CSV export (§4.16). Accounts carry `fd` (§4.5); the overview adds `streak` and `reservedForBills`.
- New error code `DUE_NOT_PENDING` (409).
- Tables `fd_details`, `recurring_expense`, `recurring_due`, `allocation_template`, `allocation_template_line`, `push_subscription`, `notification_settings` (V11–V14). The planned `streak` table isn't needed: streaks are derived on read.
- Time-based work in higher modules (due bills, evening and FD reminders) plugs into `JobRunner` through the `budgeting.DailyStep` port.

Also public, outside `/api/v1`: `GET /api/v1/ping` (no DB), `GET /actuator/health/liveness` (no DB), `POST /internal/jobs/tick` (`X-Job-Token`). OpenAPI JSON at `/v3/api-docs` in non-prod profiles only.

---

## 7. Backend architecture

### 7.1 Modular monolith (Spring Modulith)
| Module | Owns |
|---|---|
| identity | users, auth, tokens |
| profile | profile, onboarding, time zone utilities |
| ledger | ledger accounts, journals, postings, balance queries, journal invariant |
| budgeting | periods, allocations, month close orchestration, leftover policies |
| accounts | accounts, FD details, daily limit rules, account overview |
| transactions | expenses, categories, transfers, recurring expenses |
| goals | goals, contributions, milestones, sweep suggestions |
| insights | day results, summaries, anomaly detection, heatmap, (later) ML |
| notifications | notification center, web push |
| shared | Money, BusinessDate, exceptions |

Only `ledger` writes journals/postings; other modules call `LedgerService.post(JournalCommand)`.

### 7.2 Events
`ExpenseRecorded`, `ExpenseReversed`, `DayClosed(userId, accountId, date)`, `WeekClosed`, `MonthClosed`, `GoalMilestoneReached`, `AnomalyDetected`, `SweepSuggested`. Use Spring Modulith's event publication registry so events survive restarts.

### 7.3 Scheduled work on a host that sleeps
The free API instance scales to zero when idle, so in-process timers are unreliable. All period processing goes through one idempotent `JobRunner.runDueFor(userId, now)` that closes every day/week/month that has ended in the user's time zone and hasn't been closed yet (catching up on any number of missed days, oldest first).

It is triggered from three places:
1. **Lazy catch-up:** an interceptor calls it (at most once per user per 5 minutes) on authenticated requests, before the response is built. The user always sees up-to-date day results, even if no cron ran.
2. **Hourly tick:** cron-job.org (free) calls `POST /internal/jobs/tick` with header `X-Job-Token` (secret env var). This wakes the instance, runs `runDueFor` for every user, and sends due notifications (evening reminder, summaries ready). Returns `202` with a count. Rejects calls without the valid token (`401`).
3. **Nightly GitHub Actions workflow** (§14) runs ML batch jobs directly against the database.

Rules:
- Every unit of work is idempotent, keyed in `job_run(job, user_id, run_key)` (e.g. `DAY_CLOSE / user / 2026-11-24`), inserted in the same transaction as the work.
- Concurrency (tick and lazy catch-up at the same time) is handled with a Postgres advisory lock per user (`pg_try_advisory_xact_lock`). No ShedLock needed.
- Because day results are derived data, a late close produces exactly the same numbers as an on-time close.

### 7.4 Cross-cutting
- Security: stateless JWT filter; CORS restricted to frontend origin; rate-limit auth endpoints (Bucket4j).
- Observability: Spring Boot Actuator (health, metrics), structured JSON logs with request ID.
- Config via environment variables; profiles `local`, `test`, `prod`.

---

## 8. Frontend (mobile-first PWA)

### 8.1 Navigation
Bottom nav: **Home · Accounts · (+) Add · Goals · Insights**. Settings via avatar on Home.

### 8.2 Screens
| Screen | Content |
|---|---|
| Login / Register | Email, password. |
| Onboarding | 4-step wizard (§4.2). |
| Home | Main pool balance and unallocated amount; account cards (balance, today's limit ring); pending sweep suggestions; latest anomaly alert; goal progress strip. |
| Account detail | Header values (§4.8), runway warning, today's ring, week mini-bar, expense list grouped by day with day result badges, FAB quick-add. Tabs: Today · Week · Month. |
| Quick-add sheet | Amount keypad first (large), account picker (defaults to last used), category chips (most used first), optional note, date (defaults now), "exclude from daily limit" toggle. |
| Expense edit | Same form; delete with confirm. |
| Weekly summary | §4.10 weekly content. |
| Monthly summary | §4.10 monthly content incl. heatmap. |
| Goals list | Cards with image, progress bar, remaining, projected date, status line. |
| Goal detail | Progress ring, required per month/day, contribution history, contribute/withdraw buttons, milestones. |
| Insights | Anomaly list with Expected/One-time buttons; links to week/month summaries. |
| Notifications | List, mark read. |
| Settings | §4.17. |

### 8.3 UX rules
- Primary actions in the bottom 40% of the screen. Touch targets ≥ 44px.
- Saved/exceeded shown with text + icon + color.
- Skeleton loaders, optimistic UI for quick-add (rolled back on error).
- Dark mode via `prefers-color-scheme`.
- Installable PWA: manifest, icons, service worker caching app shell. Offline expense queue in IndexedDB is Phase 3 (sync with `Idempotency-Key`).
- *Clarified in Phase 3:* quick-add works offline. An expense saved without a connection (or when the request can't get through) is stored in IndexedDB with its `Idempotency-Key` and the time it was added (a "now" expense gets that time as `occurredAt`, so it keeps its day). The queue is sent oldest first when the app starts, when the connection returns, when the app comes back to the foreground, and every 30 s while items wait; it stops at the first network/server error and retries later with the same keys. A `4xx` (e.g. `PERIOD_CLOSED` after a month close) moves the item to "needs attention", where the user can record it today (new key) or discard it. There is no service-worker Background Sync: the access token lives only in page memory, so syncing needs the app open. The service worker is now a custom worker (`src/sw.ts`, injectManifest) that keeps the app-shell precache and handles `push` and `notificationclick` (in-app links only).

---

## 9. Non-functional requirements
- p95 API latency < 300 ms for reads at 10k journals per user, once the instance is warm. Cold start (instance waking) is accepted on the free tier; the native image itself must be ready in < 2 s after the container starts.
- API container memory: < 256 MB RSS under normal load (free instance limit is 512 MB).
- Database: stays well inside the Neon free limit (1 GB per project); see §14 for budgets.
- All money and date logic covered by unit tests; ≥ 80% line coverage in `ledger`, `budgeting`, `insights`, `goals`.
- No PII in logs (no emails, no amounts with notes).
- HTTPS only in prod; secure headers.
- Backups: daily Postgres dump in prod (documented in runbook).

---

## 10. Testing requirements
- **Ledger invariants:** every journal sums to zero; reversal restores balances; property-based tests (jqwik) for random journal sequences.
- **Daily limit:** the §4.8 worked example; limit change mid-month; excluded expenses; edit of a past day recomputes its result.
- **Time zones:** an expense at 23:30 in Asia/Colombo and one at 00:30 land on different business dates; a user in UTC−8 and one in UTC+5:30 get day close at their own midnight (use a fixed `Clock`).
- **Month close:** each leftover policy; negative balance carried; idempotent re-run; transactions into closed period rejected.
- **Goals:** required-per-month math, projected date, milestones fire once each.
- **Anomaly rules:** learning gate; MAD = 0 fallback; minimum absolute threshold; "one-time" labels excluded from baseline.
- **Modulith:** `ApplicationModules.of(App.class).verify()` passes.
- **API:** Testcontainers integration tests for each endpoint group including data isolation (user A cannot read user B's data → 404).
- **Frontend:** Vitest + Testing Library for components; Playwright smoke test of onboarding → add expense → see day result (mobile viewport).

---

## 11. Delivery phases & acceptance criteria

### Phase 0 — Foundation
Monorepo, Docker Compose, Maven + Vite projects, CI pipeline, Flyway baseline, Modulith skeleton, auth (register/login/refresh/logout), profile + onboarding API, frontend shell with routing, bottom nav, login/register, typed API client.
Also in Phase 0: the full free deployment pipeline from §14 (native image build, GHCR push, Koyeb deploy, Neon database, Vercel frontend with `/api` rewrite, cron-job.org tick).
**Done when:** a user can register, log in, and complete the profile step **on the deployed URLs**, the app recovers from a cold start without showing an error, and CI is green.

### Phase 1 — MVP core
Ledger module; income sources & record income; periods; accounts CRUD/archive; allocations; transfers; categories (seeded); expenses (create/edit/delete via reversal); daily limit rules; day close scheduler; account overview header; runway warning; month close with leftover policies; Home, Account detail, Quick-add, Onboarding wizard complete; daily ring + basic monthly category donut.
**Done when:** §4.8 worked example passes end-to-end through the API and is visible in the UI; month close works for all policies; all §10 ledger/daily-limit/time-zone/month-close tests pass.

### Phase 2 — Insights & goals
Weekly and monthly summaries (snapshots + live), heatmap, month-over-month trend, rule-based anomaly detection with labels, goals with contributions/withdrawals/milestones/projection, sweep-to-goal suggestions, in-app notifications, impact hint.
**Done when:** a seeded 60-day demo dataset produces correct summaries, at least one specific anomaly message, and goal projections; tests in §10 for goals and anomalies pass.

### Phase 3 — Habits & reliability
Recurring expenses, allocation templates, FD tracking and maturity reminder, streaks, Web Push, PWA install + offline expense queue with idempotent sync, CSV/PDF export.
**Done when:** expenses added offline sync without duplicates after reconnect; push notification received on an installed Android PWA.

### Phase 4 — ML (free: batch on GitHub Actions, lightweight inference in the API)
The free API instance (512 MB, fractional CPU, native image) must not train models or load ML libraries. Split the work:

**`/ml-batch` (plain JVM Java CLI, Tribuo, Apache 2.0), run nightly by GitHub Actions:**
- `train-anomaly`: for each account with ≥ 90 days of data, train a one-class model (Tribuo one-class SVM) on features: amount, category, weekday, day-of-month, days since last income, 7-day rolling spend, % of daily limit used. Excludes expenses labeled ONE_TIME.
- `score-anomaly`: score the previous day's expenses with the trained model and write `anomaly_alert` rows with `source = ML` and `model_version`. Explanation text is still generated by the rule/statistics layer (baseline vs observed); ML-only alerts without a meaningful statistical explanation are dropped.
- `forecast`: Holt-Winters with weekly seasonality per account → writes `forecast(account_id, period_id, projected_spend, projected_balance, computed_at)`. The API shows "Projected month-end spend" and "likely overspend by X" from this table.
- `train-category`: builds Naive Bayes token statistics from the user's own labeled notes → writes `category_token_stats(user_id, token, category_id, count)` plus category priors.
- Writes `ml_run(id, job, started_at, finished_at, metrics jsonb)` (forecast MAE, category accuracy on a holdout).

**`/backend` (native image) — inference only, no ML library:**
- `CategoryClassifier`: plain-Java Naive Bayes scoring over `category_token_stats` (a few dozen lines, no reflection), falling back to keyword rules and then to most-used category.
- `EnsembleDetector`: merges RULE and ML alerts for the same account/category/day into one alert.

**GitHub Actions budget:** one nightly job of a few minutes. Make the repository public or keep the job well under the monthly free minutes of a private repo.

**Done when:** on the demo dataset, the nightly workflow runs green against Neon, ensemble alerts are a superset of rule alerts with explanations, forecasts appear in the account screen, and `ml_run.metrics` records forecast error and category accuracy.

### Phase 5 — Family sharing (optional)
Household entity, member invitations, shared FAMILY accounts with per-member attribution, role-based permissions.

---

## 12. Seed / demo data
Provide a `local`-profile seeder that creates a demo user with 60 days of realistic expenses (weekday/weekend patterns, a salary each month, two accounts with daily limits, one goal, and a few deliberate spikes) so summaries, heatmaps, and anomalies are testable immediately.
*Clarified in Phase 2:* the seeder runs at startup with the `local` profile and `app.demo.enabled=true` (`DEMO_ENABLED`), creates `demo@fintrack.local` once, and builds the history by moving the local clock day by day and calling the HTTP API, so all closes, sweeps, alerts and snapshots come from the real code. `DemoDatasetTest` runs the same seeder as the Phase 2 acceptance test.

---

## 13. Out of scope for v1
Bank/SMS integration, multi-currency, investments tracking beyond FD, native mobile apps, social features.

---

## 14. Free deployment & hosting

Goal: run the whole system at $0/month for personal use. Free-tier terms change often, so the design stays portable (one Docker image + standard Postgres) and every limit below must be re-checked before go-live.

### 14.1 Topology
```
Browser / installed PWA
   │  https://<app>.vercel.app
   ▼
Vercel (Hobby) — static Vite build + PWA service worker
   │  rewrite /api/*  →  https://<api>.koyeb.app/api/*
   ▼
Koyeb free instance — Spring Boot native image (Docker, from GHCR)
   │  JDBC over TLS
   ▼
Neon free — PostgreSQL (scale to zero)
   ▲
   ├── cron-job.org — hourly POST /internal/jobs/tick (wakes API)
   └── GitHub Actions — CI/CD + nightly /ml-batch run (direct DB connection)
```

### 14.2 Components
| Concern | Service | Free-tier facts to design around |
|---|---|---|
| Frontend | **Vercel Hobby** | Static hosting, global CDN, auto-deploy from GitHub. Hobby is for personal, non-commercial use. |
| API | **Koyeb free instance** (primary) | One free web service per org: 512 MB RAM, 0.1 vCPU, 2 GB disk; scales to zero after 1 hour without traffic. |
| API fallback | **Render free web service** | Spins down after 15 min idle; wake-up takes about a minute; 750 instance hours/month. |
| Database | **Neon Free** | 1 GB storage per project, 100 CU-hours compute per project per month, scales to zero when idle. Do **not** use Render's or Koyeb's free Postgres (time-limited/expiring). |
| Container registry | GitHub Container Registry | Free for this use. |
| CI/CD + ML batch | GitHub Actions | Unlimited minutes for public repos; a monthly minutes quota for private repos. |
| External cron | cron-job.org | Free HTTP cron, hourly is enough. |
| Web Push | VAPID (self-generated keys) | No third-party service needed. |
| Errors/logs | Platform logs (Koyeb/Vercel) | Optional later: a free error-tracking tier. |

Always-on alternative (no cold starts, more ops work): an Oracle Cloud Always Free Ampere VM running Docker Compose. Its free allowance was cut in 2026 to 2 OCPU / 12 GB, capacity is often unavailable, and idle instances can be reclaimed, so treat it as an optional later migration, not the default.

### 14.3 Why these technical choices
- **GraalVM native image:** a JVM Spring Boot app on 0.1 vCPU would take tens of seconds to start and use most of the 512 MB. A native image starts in about a second with a fraction of the memory, which makes scale-to-zero acceptable.
- **No in-process schedulers:** the instance sleeps; see §7.3 (lazy catch-up + hourly tick + idempotent jobs).
- **ML in GitHub Actions:** training needs CPU and memory the free instance doesn't have, and ML libraries complicate native images. The API only reads precomputed results (§11 Phase 4).
- **Same-origin `/api` rewrite on Vercel:** keeps the refresh-token cookie first-party (SameSite=Strict works) and removes CORS.
- **Neon budget:** the API must not query the database on health checks or wake-up pings. The hourly tick touches the DB briefly; Neon then scales back to zero. Expected usage for one user: a small fraction of 100 CU-hours and well under 50 MB of data per year.

### 14.4 Configuration (environment variables)
`SPRING_PROFILES_ACTIVE=prod`, `DATABASE_URL` (Neon **direct, non-pooled** connection in JDBC form, `jdbc:postgresql://HOST/DB?sslmode=require`. Flyway's session-level migration lock does not work through a transaction-mode pooler; see ADR 0002), `DATABASE_USERNAME`, `DATABASE_PASSWORD`, `JWT_SECRET`, `JOB_TOKEN`, `VAPID_PUBLIC_KEY`, `VAPID_PRIVATE_KEY`, `APP_BASE_URL`. Secrets live in Koyeb/GitHub secret stores, never in the repo.

Spring prod settings: Hikari `maximum-pool-size=3`, `minimum-idle=0`, `idle-timeout=60s`; Flyway runs on startup; actuator exposes only `health` (liveness, no DB indicator) and `info`.

### 14.5 Pipelines (`.github/workflows/`)
- `ci.yml` (every push/PR): backend `mvnw verify` with Testcontainers, frontend lint/test/build, `ml-batch` tests.
- `deploy-api.yml` (push to `main`): build native image in Docker (multi-stage, GraalVM builder → distroless/minimal runtime) → push to GHCR → trigger Koyeb redeploy → smoke test `GET /actuator/health/liveness` and `GET /api/v1/ping`.
- Frontend: Vercel's GitHub integration builds and deploys automatically; `vercel.json` holds the `/api/*` rewrite and SPA fallback.
- `ml-nightly.yml` (cron, e.g. 01:30 UTC): build `/ml-batch`, run `train-category`, `train-anomaly`, `score-anomaly`, `forecast` against Neon using a dedicated DB role with access only to the tables it needs.
- Database backups: `backup.yml` weekly `pg_dump` from Neon, encrypted with a passphrase secret, kept as a GitHub Actions artifact (short retention) — in addition to Neon's built-in restore window.

### 14.6 Acceptance checks for the deployment
- Fresh clone + documented env vars → deployed system in under an hour (README "Deploy for free" section).
- After 2+ hours idle, opening the PWA shows cached data immediately, then fresh data once the API wakes, with no error screen.
- Skipping cron for 3 days, then opening the app, produces the same day results as if every close had run on time.
- Monthly Neon compute stays within the free allowance (check the Neon dashboard after the first month).
