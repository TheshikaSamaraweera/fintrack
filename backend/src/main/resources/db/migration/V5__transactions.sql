-- Phase 1: categories and expense metadata. The money itself lives in the ledger.

create table category (
    id         uuid primary key,
    user_id    uuid        not null references app_user (id) on delete cascade,
    name       varchar(30) not null,
    icon       varchar(30) not null,
    sort_order integer     not null default 0,
    archived   boolean     not null default false,
    created_at timestamptz not null
);
create index ix_category_user on category (user_id);

-- One row per EXPENSE journal. amount/business_date are copies of the journal's (immutable) facts so the
-- transactions module can answer its own queries; reversed_at marks the expense as edited/deleted.
create table expense_detail (
    journal_id          uuid primary key,
    user_id             uuid           not null references app_user (id) on delete cascade,
    account_id          uuid           not null,
    category_id         uuid           not null,
    amount              numeric(19, 2) not null check (amount > 0),
    business_date       date           not null,
    occurred_at         timestamptz    not null,
    note                varchar(200),
    excluded_from_limit boolean        not null default false,
    replaces            uuid,
    reversed_at         timestamptz
);
create index ix_expense_account_date on expense_detail (account_id, business_date);
create index ix_expense_account_category on expense_detail (account_id, category_id);
create index ix_expense_user_date on expense_detail (user_id, business_date);
