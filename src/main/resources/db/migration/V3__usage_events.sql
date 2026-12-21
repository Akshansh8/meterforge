-- One row per usage event. event_id is chosen by the client and is the idempotency key:
-- the UNIQUE constraint is what guarantees an event is counted once, even under concurrent retries.
create table usage_events (
    id          uuid primary key,
    event_id    varchar(128) not null unique,
    customer_id uuid         not null references customers (id),
    meter_id    uuid         not null references meters (id),
    quantity    bigint       not null check (quantity > 0),
    occurred_at timestamptz  not null,
    received_at timestamptz  not null default now()
);
