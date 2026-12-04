-- Phase 4: tables written by the nightly /ml-batch job and read by the API (SPEC §11 Phase 4).
-- The API never trains anything; it only reads these rows. All are derived and can be rebuilt by re-running the job.

-- ML alerts live next to rule alerts (source = 'ML'). notified_at: when an ML-only alert was notified.
alter table anomaly_alert
    add column model_version varchar(40),
    add column notified_at   timestamptz;
-- Rule alerts are notified when they are created; nothing to send for the existing ones.
update anomaly_alert set notified_at = created_at;

-- One trained anomaly model per account (Tribuo protobuf bytes + the feature scaling it was trained with).
create table ml_model (
    account_id    uuid primary key,
    user_id       uuid             not null references app_user (id) on delete cascade,
    model_version varchar(40)      not null,
    trained_at    timestamptz      not null,
    threshold     double precision not null,
    payload       bytea            not null,
    feature_stats jsonb            not null
);
create index ix_ml_model_user on ml_model (user_id);

-- Expected limit-counting spend for each remaining day of the month (Holt-Winters, weekly seasonality).
-- The API adds it to what was actually spent so far, so the projection moves as expenses come in.
create table forecast_day (
    account_id     uuid           not null,
    user_id        uuid           not null references app_user (id) on delete cascade,
    business_date  date           not null,
    expected_spend numeric(19, 2) not null check (expected_spend >= 0),
    model_version  varchar(40)    not null,
    computed_at    timestamptz    not null,
    primary key (account_id, business_date)
);
create index ix_forecast_day_user on forecast_day (user_id);

-- Naive Bayes statistics from the user's own expense notes: in how many notes of a category a word appears,
-- and how many notes each category has (the prior).
create table category_token_stats (
    user_id     uuid        not null references app_user (id) on delete cascade,
    token       varchar(40) not null,
    category_id uuid        not null,
    count       integer     not null check (count > 0),
    primary key (user_id, token, category_id)
);

create table category_prior (
    user_id     uuid    not null references app_user (id) on delete cascade,
    category_id uuid    not null,
    docs        integer not null check (docs > 0),
    primary key (user_id, category_id)
);

-- One row per nightly job run, with its quality figures (forecast error, category accuracy, alert counts).
create table ml_run (
    id          uuid primary key,
    job         varchar(20) not null,
    started_at  timestamptz not null,
    finished_at timestamptz,
    status      varchar(10) not null check (status in ('RUNNING', 'SUCCESS', 'PARTIAL', 'FAILED')),
    metrics     jsonb       not null default '{}'
);
create index ix_ml_run_job on ml_run (job, started_at);
