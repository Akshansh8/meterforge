# MeterForge

[![CI](https://github.com/Akshansh8/meterforge/actions/workflows/ci.yml/badge.svg)](https://github.com/Akshansh8/meterforge/actions/workflows/ci.yml)

A usage-metering and billing backend. Companies send usage events (API calls, GB, minutes, AI tokens); MeterForge counts them, applies pricing plans and produces correct monthly invoices.

Money has to be correct, so the project is built around the hard problems of billing systems: duplicate events, money precision, late events, tiered pricing, re-runnable invoice jobs and time zones. Each one has tests, and each design choice is written down with what was rejected in [DECISIONS.md](DECISIONS.md).

> **Status:** V1 (core billing engine) is feature-complete: ingestion, aggregation, pricing, invoices, API test suite, CI, Docker and seed data. Next: V2 (async ingestion on AWS). See [docs/PLAN.md](docs/PLAN.md) for the schedule.

## Architecture

```mermaid
flowchart LR
    Client["API client"] -->|"POST /events"| Ingest["Idempotent ingestion"]
    Ingest -->|"INSERT ... ON CONFLICT DO NOTHING"| PG[("PostgreSQL 16<br/>Flyway migrations")]
    PG --> Usage["Usage aggregation<br/>event time, UTC"]
    Usage --> Job["Invoice job<br/>re-runnable, per-customer lock"]
    Pricing["Pricing engine<br/>plain Java, graduated tiers"] --> Job
    Job -->|"UNIQUE (customer, period)"| PG
```

The pricing engine knows nothing about Spring or the database: it turns a quantity and a tier list into an amount, which is why it can be tested at every boundary without any infrastructure. Everything that must never happen twice (an event, an invoice) is enforced by a database constraint, not by application code alone.

V2 moves ingestion behind SQS and deploys to AWS; V3 adds an AI Ops Agent.

## Tech stack

Java 21, Spring Boot 4.2 (Web MVC, Data JPA, Validation), PostgreSQL 16, Flyway, JUnit 5, Testcontainers, REST Assured, Maven, Docker, GitHub Actions. Later: AWS (ECS or EC2, RDS, SQS), Terraform or CDK, OpenTelemetry.

## Run it

### Everything in Docker (needs only Docker)

```bash
docker compose up -d --build                    # PostgreSQL + the application
docker compose --profile seed run --rm seed     # optional: load demo data through the API
curl localhost:8080/health
```

- If port 8080 is taken, set `APP_PORT`, for example `APP_PORT=8090 docker compose up -d --build`.
- The seed prints two curl commands for the demo customer. Their invoices show a late-event adjustment (see below).
- Start from scratch with `docker compose down -v`.

### Develop locally (needs JDK 21 and Docker)

```bash
docker compose up -d postgres
./mvnw spring-boot:run
```

- Postgres is exposed on host port **5433** (to avoid clashing with a local Postgres on 5432).
- If port 8080 is busy, set `PORT`, for example `PORT=8081 ./mvnw spring-boot:run`.
- Maven uses `JAVA_HOME`, so make sure it points at a JDK 21 (`./mvnw -v` shows the Java version).

### Tests

```bash
./mvnw verify    # Docker must be running; Testcontainers starts its own PostgreSQL
```

Unit tests cover the pricing engine at every tier boundary. Integration tests and the REST Assured API suite run the real application against a real PostgreSQL, including concurrency cases (50 threads sending one event, 20 threads generating one invoice). CI runs the same command on every push.

## What the demo data shows

The seed creates a plan "first 1,000 calls free, then 10 paise each" and a customer, Acme Corp:

| Month | Usage | Invoice |
|---|---|---|
| Two months ago (A) | 1,200 calls, 250 MB | 2,500 paise: 200 paid calls x 10 + 250 MB x 2 |
| A, after invoicing | 300 more calls arrive **late**; one old event is re-sent | The A invoice is **not** changed; the re-sent event is counted once |
| Last month (B) | 1,800 calls, 300 MB | 11,600 paise: 800 x 10 + 300 x 2, plus a 3,000 **adjustment** for the late A calls |

## API

| Endpoint | Description |
|---|---|
| `GET /health` | Liveness: `{"status":"ok"}` |
| `POST /customers` | Create a customer (`name`, `email`; email is unique) |
| `GET /customers/{id}` | Fetch a customer |
| `POST /meters` | Create a meter (`code`, `unit`, optional `description`). Code is `lower_snake_case`; code and unit are immutable |
| `GET /meters`, `GET /meters/{id}` | List meters, fetch one |
| `POST /plans` | Create a plan (`name`, 3-letter `currency`, `tiers`: `meterId`, `fromQty`, optional `toQty`, `unitPriceMinor`). Prices are in minor units (paise, cents) |
| `GET /plans/{id}` | Fetch a plan with its tiers |
| `POST /subscriptions` | Put a customer on a plan (`customerId`, `planId`, `startDate`, optional `endDate`) |
| `POST /events` | Record one usage event (`eventId`, `customerId`, `meterId`, `quantity`, `occurredAt`). 201 when stored, 200 when `eventId` was already seen |
| `POST /events/batch` | Up to 100 events; 200 with a per-event `ACCEPTED`/`DUPLICATE` result, in input order. One invalid event rejects the whole batch |
| `POST /invoices` | Generate the invoice for a customer and a finished UTC month (`{"customerId","period":"2026-03"}`). 201 when created, 200 with the same invoice if it already exists |
| `POST /invoice-runs` | The invoice job: invoice every customer with a subscription in the month; per-customer `CREATED` / `EXISTING` / `FAILED`. Safe to repeat |
| `GET /invoices/{id}`, `GET /customers/{id}/invoices` | Read invoices with their lines |
| `GET /customers/{id}/usage?from=&to=` | Total quantity and event count per meter for the half-open UTC range `[from, to)`; both are ISO-8601 instants. Counted by event time, so late events land in the period they belong to |

Errors are JSON: `{"error": "..."}` with 400 for invalid input or a reference to something that does not exist, 404 for an unknown id in the URL and 409 for duplicates.

Example:

```bash
curl -X POST localhost:8080/meters -H 'Content-Type: application/json' \
  -d '{"code":"api_calls","unit":"count","description":"API calls"}'
```

## Project layout

```
src/main/java/dev/meterforge/   application code, one package per domain area
src/main/resources/db/migration Flyway migrations
src/test/java/dev/meterforge/   unit, integration and REST Assured API tests
scripts/seed.sh                 demo data, loaded through the public API
Dockerfile, docker-compose.yml  container image and the local stack
docs/PLAN.md                    build plan and schedule
docs/performance/               measured query performance
DECISIONS.md                    design decisions and trade-offs
IDEAS.md                        parked ideas, out of current scope
```

## Five design decisions

Each is a trade-off; the full reasoning and the rejected options are in [DECISIONS.md](DECISIONS.md).

1. **Duplicate events: let the database decide.** `event_id` is unique and the insert is `ON CONFLICT DO NOTHING`, so "is this a duplicate?" and "store it" are one atomic step. A check-then-insert in application code races under retries; this cannot. Trade-off: first write wins, and a re-sent event with a different payload is silently treated as a duplicate (detecting that is parked in IDEAS.md).
2. **Money: whole minor units in `bigint`, never floating point.** Prices and quantities are integers, so there is no division and no rounding anywhere, and overflow throws instead of wrapping. Trade-off: no fractional quantities (for example 0.5 GB), so a meter must be defined in its smallest billable unit.
3. **Tiered pricing is graduated, with a defined boundary.** Each unit is charged at the rate of the tier it falls in; the unit at a boundary belongs to the lower tier, so 1,000 units on a "first 1,000 free" plan cost 0 and 1,001 cost one unit's price. Volume pricing was rejected because it makes the bill jump at each boundary. Trade-off: customers on a plan cannot get "everything at the lower rate once you pass 1,000"; that would be a separate plan type.
4. **Late events: count by event time, never rewrite an invoice.** Usage belongs to the UTC month in which it happened, and an issued invoice is immutable. Late usage is billed as an adjustment line on the next invoice, sized as (true price now) minus (everything already billed for that month), so each late event is billed exactly once. Trade-off: a customer sees the correction one invoice later instead of a changed old invoice.
5. **Re-runnable invoice job: constraints plus a lock.** `UNIQUE (customer_id, period_start)` makes a second run or a concurrent run return the existing invoice. A per-customer advisory lock additionally stops two different months being generated at once from both billing the same late usage (found by a concurrency test). Each customer is its own transaction, so one failure is reported and does not stop the others. Trade-off: invoicing for one customer is serialised, which is fine at one invoice per month.

Query performance is measured, not assumed: the aggregation index takes the usage query from a median of 58.7 ms to 1.1 ms on 1M rows ([docs/performance/usage-aggregation.md](docs/performance/usage-aggregation.md)).

## Workflow

Work happens on short-lived branches and reaches `main` through pull requests.

```bash
git checkout main && git pull
git checkout -b feature/<short-topic>   # feature/, fix/, refactor/, docs/ or chore/
# ... commit using Conventional Commits: feat:, fix:, refactor:, docs:, chore:, test:
./mvnw verify                           # must pass before opening a PR
git push -u origin feature/<short-topic>
```

Open a pull request into `main`, merge it, then delete the branch.
