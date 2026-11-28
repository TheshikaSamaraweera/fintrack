-- Phase 1: double-entry ledger. Journals and postings are immutable; balances are derived.

create table ledger_account (
    id      uuid primary key,
    user_id uuid        not null references app_user (id) on delete cascade,
    kind    varchar(12) not null check (kind in ('MAIN_POOL', 'INCOME', 'ACCOUNT', 'EXPENSE', 'GOAL')),
    -- income source / account / category / goal id; the nil UUID for MAIN_POOL
    ref_id  uuid        not null
);
create unique index ux_ledger_account_ref on ledger_account (user_id, kind, ref_id);

create table journal (
    id              uuid primary key,
    user_id         uuid         not null references app_user (id) on delete cascade,
    type            varchar(20)  not null check (type in ('INCOME', 'ALLOCATION', 'EXPENSE', 'TRANSFER',
                                     'GOAL_CONTRIBUTION', 'GOAL_WITHDRAWAL', 'SWEEP', 'REVERSAL')),
    business_date   date         not null,
    occurred_at     timestamptz  not null,
    description     varchar(200),
    period_id       uuid         not null,
    reversal_of     uuid references journal (id),
    replaces        uuid references journal (id),
    idempotency_key varchar(100),
    request_hash    varchar(64),
    created_at      timestamptz  not null,
    check ((type = 'REVERSAL') = (reversal_of is not null))
);
create index ix_journal_user_date on journal (user_id, business_date);
create unique index ux_journal_idempotency on journal (user_id, idempotency_key) where idempotency_key is not null;
-- A journal can be reversed at most once.
create unique index ux_journal_reversal_of on journal (reversal_of) where reversal_of is not null;

create table posting (
    id                bigint generated always as identity primary key,
    journal_id        uuid           not null references journal (id) on delete cascade,
    ledger_account_id uuid           not null references ledger_account (id) on delete cascade,
    -- positive = money into that ledger account
    amount            numeric(19, 2) not null check (amount <> 0)
);
create index ix_posting_ledger_account on posting (ledger_account_id);
create index ix_posting_journal on posting (journal_id);

-- Every journal balances: checked at commit, after all its postings are inserted.
create function ledger_check_journal_balanced() returns trigger
    language plpgsql as
$$
declare
    total numeric(19, 2);
    legs  integer;
begin
    select coalesce(sum(amount), 0), count(*) into total, legs from posting where journal_id = new.journal_id;
    if legs < 2 or total <> 0 then
        raise exception 'journal % is unbalanced (% postings, sum %)', new.journal_id, legs, total
            using errcode = '23514';
    end if;
    return null;
end;
$$;

create constraint trigger tr_posting_balanced
    after insert on posting
    deferrable initially deferred
    for each row execute function ledger_check_journal_balanced();

-- Journals and postings are never updated. Edits are reversals.
create function ledger_reject_update() returns trigger
    language plpgsql as
$$
begin
    raise exception 'ledger rows are immutable (%)', tg_table_name using errcode = '23514';
end;
$$;

create trigger tr_journal_immutable before update on journal
    for each row execute function ledger_reject_update();
create trigger tr_posting_immutable before update on posting
    for each row execute function ledger_reject_update();
