-- Phase 1: day results (derived; can be recomputed from expenses and limit rules at any time).

create table day_result (
    account_id    uuid           not null,
    user_id       uuid           not null references app_user (id) on delete cascade,
    business_date date           not null,
    limit_amount  numeric(19, 2) not null,
    spent         numeric(19, 2) not null,
    result        numeric(19, 2) not null,
    status        varchar(9)     not null check (status in ('SAVED', 'EXCEEDED', 'ON_TARGET')),
    computed_at   timestamptz    not null,
    primary key (account_id, business_date)
);
create index ix_day_result_user_date on day_result (user_id, business_date);
