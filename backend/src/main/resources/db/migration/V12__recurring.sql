-- Phase 3: recurring bills (SPEC §4.14). A bill never posts by itself: on its due day a PENDING due is
-- created, and confirming it records an expense excluded from the daily limit.

create table recurring_expense (
    id           uuid primary key,
    user_id      uuid           not null references app_user (id) on delete cascade,
    account_id   uuid           not null,
    category_id  uuid           not null,
    name         varchar(40)    not null,
    amount       numeric(19, 2) not null check (amount > 0),
    day_of_month smallint       not null check (day_of_month between 1 and 31),
    active       boolean        not null default true,
    created_on   date           not null,
    created_at   timestamptz    not null
);
create index ix_recurring_user on recurring_expense (user_id);

create table recurring_due (
    id           uuid primary key,
    user_id      uuid           not null references app_user (id) on delete cascade,
    recurring_id uuid           not null references recurring_expense (id) on delete cascade,
    due_date     date           not null,
    amount       numeric(19, 2) not null,
    status       varchar(9)     not null check (status in ('PENDING', 'CONFIRMED', 'SKIPPED', 'MISSED')),
    journal_id   uuid,
    settled_at   timestamptz,
    created_at   timestamptz    not null,
    unique (recurring_id, due_date)
);
create index ix_recurring_due_user_status on recurring_due (user_id, status);
