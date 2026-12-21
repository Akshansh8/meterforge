# MeterForge

[![CI](https://github.com/Akshansh8/meterforge/actions/workflows/ci.yml/badge.svg)](https://github.com/Akshansh8/meterforge/actions/workflows/ci.yml)

A usage-metering and billing backend. Companies send usage events (API calls, GB, minutes, AI tokens); MeterForge counts them, applies pricing plans and produces correct monthly invoices.

Money has to be correct, so the project is built around the hard problems of billing systems: duplicate events, money precision, late events, tiered pricing, re-runnable invoice jobs and time zones.

> **Status:** V1 (core billing engine), Week 6 of 8. Customers, meters, plans with tiers and subscriptions work; idempotent usage-event ingestion and per-meter usage aggregation work; graduated-tier pricing and monthly invoices (with a re-runnable invoice job and late-usage adjustments) work; a REST Assured API suite runs in GitHub Actions CI on every push; Docker packaging, seed data and the demo are next. See [docs/PLAN.md](docs/PLAN.md) for the schedule.

## Architecture

Current state (V1 skeleton):

```mermaid
flowchart LR
    Client["API client"] -->|REST/JSON| API["MeterForge API<br/>Spring Boot 4, Java 21"]
    API --> PG[("PostgreSQL 16<br/>Flyway migrations")]
```

Target for V1: customers, meters, plans with tiers, subscriptions, idempotent usage events (`UNIQUE(event_id)`), aggregation, a pure-Java pricing engine and a re-runnable invoice job (`UNIQUE(customer_id, period_start)`). V2 moves ingestion behind SQS and deploys to AWS; V3 adds an AI Ops Agent.

## Tech stack

Java 21, Spring Boot 4.2 (Web MVC, Data JPA, Validation), PostgreSQL, Flyway, JUnit 5, Testcontainers, Maven, Docker Compose. Later: REST Assured, GitHub Actions, AWS (ECS or EC2, RDS, SQS), Terraform or CDK, OpenTelemetry.

## Run locally

Prerequisites: JDK 21, Docker.

```bash
docker compose up -d
./mvnw spring-boot:run
curl localhost:8080/health
```

- Postgres is exposed on host port **5433** (to avoid clashing with a local Postgres on 5432).
- If port 8080 is busy, set `PORT`, for example `PORT=8081 ./mvnw spring-boot:run`.
- Maven uses `JAVA_HOME`, so make sure it points at a JDK 21 (`./mvnw -v` shows the Java version).
- To reset the local database: `docker compose down -v`.

Run the tests (Docker must be running; Testcontainers starts its own Postgres):

```bash
./mvnw verify
```

## API (current)

| Endpoint | Description |
|---|---|
| `GET /health` | Liveness: `{"status":"ok"}` |
| `POST /customers` | Create a customer (`name`, `email`; email is unique) |
| `GET /customers/{id}` | Fetch a customer |
| `POST /meters` | Create a meter (`code`, `unit`, optional `description`). Code is `lower_snake_case`; code and unit are immutable |
| `GET /meters` | List meters |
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
src/test/java/dev/meterforge/   integration tests (real app + Testcontainers Postgres)
docker-compose.yml              local Postgres
docs/PLAN.md                    build plan and schedule
DECISIONS.md                    design decisions and trade-offs
IDEAS.md                        parked ideas, out of current scope
```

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

## Design decisions

See [DECISIONS.md](DECISIONS.md). Five key decisions (idempotency, money in minor units, late-event rule, safe invoice re-runs, UTC billing periods) will be written up here when V1 is complete.
