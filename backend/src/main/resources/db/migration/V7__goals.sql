-- Phase 2: savings goals, milestones and sweep-to-goal suggestions (SPEC §4.12).
-- A goal's saved amount is its GOAL ledger balance; nothing here stores money.

create table goal (
    id            uuid primary key,
    user_id       uuid           not null references app_user (id) on delete cascade,
    name          varchar(40)    not null,
    icon          varchar(30)    not null,
    target_amount numeric(19, 2) not null check (target_amount > 0),
    target_date   date,
    priority      integer        not null,
    status        varchar(8)     not null check (status in ('ACTIVE', 'ACHIEVED', 'ARCHIVED')),
    achieved_at   timestamptz,
    created_at    timestamptz    not null
);
create index ix_goal_user on goal (user_id);
create unique index ux_goal_user_name on goal (user_id, lower(name)) where status <> 'ARCHIVED';

-- One row per milestone ever reached, so each fires once even if money is withdrawn and re-added.
create table goal_milestone (
    goal_id    uuid        not null references goal (id) on delete cascade,
    percent    smallint    not null check (percent in (25, 50, 75, 100)),
    reached_at timestamptz not null,
    primary key (goal_id, percent)
);

create table sweep_suggestion (
    id            uuid primary key,
    user_id       uuid           not null references app_user (id) on delete cascade,
    account_id    uuid           not null,
    goal_id       uuid           not null references goal (id) on delete cascade,
    amount        numeric(19, 2) not null check (amount > 0),
    business_date date           not null,
    expires_on    date           not null,
    status        varchar(9)     not null check (status in ('PENDING', 'ACCEPTED', 'DISMISSED')),
    journal_id    uuid,
    created_at    timestamptz    not null,
    resolved_at   timestamptz
);
-- A day closes once, but day results can be recomputed: never suggest the same day twice.
create unique index ux_sweep_account_day on sweep_suggestion (account_id, business_date);
create index ix_sweep_user_status on sweep_suggestion (user_id, status);
