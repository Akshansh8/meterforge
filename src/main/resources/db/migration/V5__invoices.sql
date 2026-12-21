-- One invoice per customer per billing month. UNIQUE (customer_id, period_start) is what makes the invoice
-- job safe to re-run and safe under concurrent runs: the second writer cannot create a duplicate.
-- period_start is the first day of a UTC calendar month; period_end is the first day of the next month.
create table invoices (
    id           uuid primary key,
    customer_id  uuid        not null references customers (id),
    period_start date        not null,
    period_end   date        not null,
    currency     varchar(3)  not null check (currency ~ '^[A-Z]{3}$'),
    total_minor  bigint      not null,
    generated_at timestamptz not null default now(),
    constraint uq_invoices_customer_period unique (customer_id, period_start),
    constraint ck_invoices_period check (period_end > period_start)
);

-- usage_period_start says which month's usage a line prices. For a USAGE line it equals the invoice's
-- period_start; an ADJUSTMENT line corrects an earlier month after late events arrived.
create table invoice_lines (
    id                uuid primary key,
    invoice_id        uuid        not null references invoices (id) on delete cascade,
    meter_id          uuid        not null references meters (id),
    kind              varchar(16) not null check (kind in ('USAGE', 'ADJUSTMENT')),
    usage_period_start date       not null,
    quantity          bigint      not null,
    amount_minor      bigint      not null
);
create index idx_invoice_lines_invoice on invoice_lines (invoice_id);
