-- Phase 3: allocation templates (SPEC §4.6), a saved split of the main pool applied in one tap.

create table allocation_template (
    id         uuid primary key,
    user_id    uuid        not null references app_user (id) on delete cascade,
    name       varchar(40) not null,
    created_at timestamptz not null
);
create unique index ux_allocation_template_name on allocation_template (user_id, lower(name));

create table allocation_template_line (
    template_id uuid           not null references allocation_template (id) on delete cascade,
    position    smallint       not null,
    to_type     varchar(7)     not null check (to_type in ('ACCOUNT', 'GOAL')),
    to_id       uuid           not null,
    amount      numeric(19, 2) not null check (amount > 0),
    primary key (template_id, position)
);
