-- Phase 0 foundation: identity, profile, scheduler idempotency, Modulith event registry.

create table app_user (
    id            uuid primary key,
    email         varchar(254) not null,
    password_hash varchar(100) not null,
    created_at    timestamptz  not null
);
create unique index ux_app_user_email on app_user (email);

create table refresh_token (
    id          uuid primary key,
    user_id     uuid        not null references app_user (id) on delete cascade,
    token_hash  varchar(64) not null,
    created_at  timestamptz not null,
    expires_at  timestamptz not null,
    revoked_at  timestamptz
);
create unique index ux_refresh_token_hash on refresh_token (token_hash);
create index ix_refresh_token_user on refresh_token (user_id);

create table profile (
    user_id      uuid primary key references app_user (id) on delete cascade,
    display_name varchar(60)  not null,
    currency     varchar(3)     not null,
    time_zone    varchar(64)  not null,
    week_start   varchar(9)   not null default 'MONDAY',
    locale       varchar(35)  not null default 'en',
    onboarded_at timestamptz  not null,
    updated_at   timestamptz  not null,
    constraint ck_profile_week_start check (week_start in
        ('MONDAY','TUESDAY','WEDNESDAY','THURSDAY','FRIDAY','SATURDAY','SUNDAY'))
);

-- One row per completed unit of scheduled work, e.g. ('DAY_CLOSE', user, '2026-11-24').
create table job_run (
    job          varchar(40)  not null,
    user_id      uuid         not null references app_user (id) on delete cascade,
    run_key      varchar(40)  not null,
    completed_at timestamptz  not null,
    primary key (job, user_id, run_key)
);

-- Spring Modulith event publication registry (JPA).
create table event_publication (
    id               uuid primary key,
    listener_id      text        not null,
    event_type       text        not null,
    serialized_event text        not null,
    publication_date timestamptz not null,
    completion_date  timestamptz
);
create index ix_event_publication_incomplete on event_publication (completion_date) where completion_date is null;
