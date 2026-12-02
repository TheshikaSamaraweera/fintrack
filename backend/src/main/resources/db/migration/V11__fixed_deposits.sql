-- Phase 3: fixed deposit terms for FIXED_DEPOSIT accounts (SPEC §4.5). Display-only figures; the money
-- itself is the account's ledger balance.

create table fd_details (
    account_id    uuid primary key references account (id) on delete cascade,
    principal     numeric(19, 2) not null check (principal > 0),
    interest_rate numeric(5, 2)  not null check (interest_rate >= 0 and interest_rate <= 100),
    start_date    date           not null,
    maturity_date date           not null,
    auto_renew    boolean        not null default false,
    check (maturity_date > start_date)
);
create index ix_fd_maturity on fd_details (maturity_date);
