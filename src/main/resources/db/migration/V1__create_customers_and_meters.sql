create table customers (
    id         uuid primary key,
    name       varchar(200) not null,
    email      varchar(320) not null unique,
    created_at timestamptz  not null default now()
);

-- A meter is what is being counted: code api_calls with unit count, storage_gb with unit gb.
create table meters (
    id          uuid primary key,
    code        varchar(64) not null unique,
    unit        varchar(32) not null,
    description varchar(500),
    created_at  timestamptz not null default now()
);
