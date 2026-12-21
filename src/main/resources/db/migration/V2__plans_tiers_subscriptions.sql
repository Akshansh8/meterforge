create table plans (
    id         uuid primary key,
    name       varchar(200) not null unique,
    currency   varchar(3)   not null check (currency ~ '^[A-Z]{3}$'),
    created_at timestamptz  not null default now()
);

-- Money is stored in minor units (paise, cents) as bigint: never floating point.
-- Quantities are whole units. How tiers combine (graduated vs volume) is decided by the pricing engine.
create table plan_tiers (
    id                uuid primary key,
    plan_id           uuid   not null references plans (id) on delete cascade,
    meter_id          uuid   not null references meters (id),
    from_qty          bigint not null check (from_qty >= 0),
    to_qty            bigint check (to_qty > from_qty),
    unit_price_minor  bigint not null check (unit_price_minor >= 0),
    constraint uq_plan_tiers_plan_meter_from unique (plan_id, meter_id, from_qty)
);
create index idx_plan_tiers_plan on plan_tiers (plan_id);

create table subscriptions (
    id          uuid primary key,
    customer_id uuid not null references customers (id),
    plan_id     uuid not null references plans (id),
    start_date  date not null,
    end_date    date check (end_date >= start_date),
    created_at  timestamptz not null default now()
);
create index idx_subscriptions_customer on subscriptions (customer_id);
create index idx_subscriptions_plan on subscriptions (plan_id);
