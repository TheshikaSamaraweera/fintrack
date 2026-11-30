-- Phase 2: in-app notification center (SPEC §4.15).

create table notification (
    id         uuid primary key,
    user_id    uuid         not null references app_user (id) on delete cascade,
    type       varchar(20)  not null,
    title      varchar(120) not null,
    body       varchar(400) not null,
    payload    jsonb,
    -- the same event never notifies twice (e.g. 'limit-exceeded:<account>:<date>')
    dedupe_key varchar(150) not null,
    read_at    timestamptz,
    created_at timestamptz  not null
);
create unique index ux_notification_dedupe on notification (user_id, dedupe_key);
create index ix_notification_user_created on notification (user_id, created_at desc, id desc);
