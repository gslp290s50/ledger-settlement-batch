create table if not exists ledger_entry
(
    id           bigserial primary key,
    iban         varchar(34)    not null,
    amount       numeric(19, 2) not null,
    currency     char(3)        not null,
    booking_date date           not null,
    status       varchar(16)    not null default 'NEW',
    version      bigint         not null default 0
);

create index if not exists ledger_entry_pending_idx
    on ledger_entry (status, id);

create table if not exists settlement
(
    id         bigserial primary key,
    entry_id   bigint         not null unique references ledger_entry (id),
    iban       varchar(34)    not null,
    net_amount numeric(19, 2) not null,
    fee        numeric(19, 2) not null,
    currency   char(3)        not null,
    booked_at  timestamptz    not null default now()
);
