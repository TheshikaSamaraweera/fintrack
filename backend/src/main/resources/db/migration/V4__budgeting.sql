-- Phase 1: income sources and monthly periods.

create table income_source (
    id              uuid primary key,
    user_id         uuid           not null references app_user (id) on delete cascade,
    name            varchar(40)    not null,
    type            varchar(10)    not null check (type in ('SALARY', 'FREELANCE', 'RENTAL', 'OTHER')),
    expected_amount numeric(19, 2) check (expected_amount > 0),
    recurrence      varchar(10)    not null check (recurrence in ('MONTHLY', 'ONE_TIME')),
    day_of_month    smallint check (day_of_month between 1 and 31),
    active          boolean        not null default true,
    created_at      timestamptz    not null,
    check (recurrence <> 'MONTHLY' or day_of_month is not null)
);
create index ix_income_source_user on income_source (user_id);

create table period (
    id         uuid primary key,
    user_id    uuid        not null references app_user (id) on delete cascade,
    year_month varchar(7)  not null,
    status     varchar(6)  not null check (status in ('OPEN', 'CLOSED')),
    opened_at  timestamptz not null,
    closed_at  timestamptz
);
create unique index ux_period_user_month on period (user_id, year_month);
create unique index ux_period_one_open on period (user_id) where status = 'OPEN';
