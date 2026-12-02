-- Phase 3: Web Push subscriptions and notification preferences (SPEC §4.15, §4.17).

create table push_subscription (
    id              uuid primary key,
    user_id         uuid          not null references app_user (id) on delete cascade,
    endpoint        varchar(1000) not null unique,
    p256dh          varchar(120)  not null,
    auth            varchar(40)   not null,
    created_at      timestamptz   not null,
    last_success_at timestamptz
);
create index ix_push_subscription_user on push_subscription (user_id);

-- No row = defaults: evening reminder at 20:00, every type pushed.
create table notification_settings (
    user_id      uuid primary key references app_user (id) on delete cascade,
    -- local hour 0–23 for the evening log reminder; null = off
    evening_hour smallint check (evening_hour between 0 and 23),
    -- types that are also sent as push (in-app always gets everything)
    push_types   varchar(20)[] not null
);
