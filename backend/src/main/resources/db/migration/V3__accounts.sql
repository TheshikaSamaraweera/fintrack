-- Phase 1: envelope accounts and daily limit rules.

create table account (
    id                 uuid primary key,
    user_id            uuid        not null references app_user (id) on delete cascade,
    name               varchar(40) not null,
    type               varchar(14) not null check (type in ('SPENDING', 'FAMILY', 'SAVINGS', 'FIXED_DEPOSIT')),
    color              varchar(7)  not null,
    icon               varchar(30) not null,
    sort_order         integer     not null default 0,
    leftover_policy    varchar(20) not null default 'CARRY_FORWARD'
        check (leftover_policy in ('CARRY_FORWARD', 'SWEEP_TO_POOL', 'SWEEP_TO_ACCOUNT', 'SWEEP_TO_GOAL')),
    leftover_target_id uuid,
    archived           boolean     not null default false,
    created_at         timestamptz not null
);
create index ix_account_user on account (user_id);

-- amount null = no limit from this date on.
create table daily_limit_rule (
    id             uuid primary key,
    account_id     uuid           not null references account (id) on delete cascade,
    amount         numeric(19, 2) check (amount > 0),
    effective_from date           not null,
    created_at     timestamptz    not null
);
create unique index ux_daily_limit_rule on daily_limit_rule (account_id, effective_from);
