-- Phase 2: anomaly alerts, summary snapshots, anomaly sensitivity (SPEC §4.10, §4.11, §4.17).

create table anomaly_alert (
    id            uuid primary key,
    user_id       uuid           not null references app_user (id) on delete cascade,
    account_id    uuid           not null,
    category_id   uuid           not null,
    scope         varchar(4)     not null check (scope in ('DAY', 'WEEK')),
    -- the day (DAY) or the first day of the week (WEEK)
    business_date date           not null,
    observed      numeric(19, 2) not null,
    baseline      numeric(19, 2) not null,
    ratio         numeric(8, 2),
    message       varchar(300)   not null,
    label         varchar(8) check (label in ('EXPECTED', 'ONE_TIME')),
    source        varchar(4)     not null default 'RULE' check (source in ('RULE', 'ML')),
    created_at    timestamptz    not null,
    labeled_at    timestamptz
);
create unique index ux_anomaly_unit on anomaly_alert (account_id, category_id, scope, business_date, source);
create index ix_anomaly_user_date on anomaly_alert (user_id, business_date);

-- Derived, rebuildable snapshots written at week/month close. account_id null = all accounts.
create table period_summary (
    id         uuid primary key,
    user_id    uuid        not null references app_user (id) on delete cascade,
    scope      varchar(5)  not null check (scope in ('WEEK', 'MONTH')),
    account_id uuid,
    start_date date        not null,
    end_date   date        not null,
    payload    jsonb       not null,
    created_at timestamptz not null
);
create unique index ux_period_summary_unit on period_summary
    (user_id, scope, coalesce(account_id, '00000000-0000-0000-0000-000000000000'::uuid), start_date);

alter table profile
    add column anomaly_sensitivity varchar(6) not null default 'NORMAL'
        check (anomaly_sensitivity in ('LOW', 'NORMAL', 'HIGH'));
