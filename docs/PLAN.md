# MeterForge: Compressed Build Plan (Dec 21, 2026 – Mar 31, 2027)

**One line:** MeterForge is a usage-metering and billing backend. Companies send usage events (API calls, GB, minutes, AI tokens); MeterForge counts them, applies pricing plans and produces correct monthly invoices.

**Source of truth:** `MeterForge Plan.md` (the original, Dec 2026 – Dec 2027). This file changes **only the calendar**. Every feature, test, deliverable and "done when" item from the original is kept. Tech stack, core domain, data model, V1 API and the six hard problems are exactly as in the original.

**Status:** Weeks 1 and 2 done (Dec 21-22): Spring Boot 4.2.1, Java 21, `/health`, Compose Postgres, Flyway V1-V2, customers, meters, plans with tiers and subscriptions, 19 passing integration tests. Weeks 3 and 4 merged. Week 5 merged. Weeks 6-7 work (REST Assured API suite, GitHub Actions CI; FastAPI dropped) done on `feature/week6-api-tests-and-ci`, 95 passing tests; awaiting merge. Open: the `fix/invoice-adjustment-race` PR. Next: week 8, Dockerfile, full compose, seed script, README polish, demo video.

---

## Capacity: the honest math

The original spread this work over 12 months. Nothing is cut, so the only lever is hours per week.

| Phase | Dates | Weeks | Hours/week | Hours |
|---|---|---|---|---|
| V1 Core billing engine | Dec 21 – Feb 14 | 8 (2 are the lighter trip weeks) | ~16 (trip weeks ~8) | ~110 |
| V2 Production backend on AWS | Feb 15 – Mar 14 | 4 | ~25 | ~100 |
| V3 AI layer | Mar 15 – Mar 28 | 2 | ~28 | ~56 |
| V4 Polish and interviews | Mar 29–31, plus a weekly slot from Week 8 | – | – | ~20 |

That is about **285 hours in 14 weeks, roughly 20 hours a week on average, and 25–28 a week from mid-February**. It is only realistic if the Mon/Wed/Fri blocks grow to 3 hours and both weekend days are build days. If your real capacity is lower, **move the dates, not the features**: the order of work below stays the same, and a late finish just pushes V3 and V4 into April.

---

## Tech stack (locked, unchanged)

| Layer | Choice |
|---|---|
| Language | Java 21 |
| Framework | Spring Boot 4 (Web, Data JPA, Validation, Security later). Changed from the original's Boot 3 by the owner; see `DECISIONS.md` 001 |
| Database | PostgreSQL |
| Migrations | Flyway |
| Tests | JUnit 5, Testcontainers, REST Assured |
| Build / CI | Maven, GitHub Actions |
| Containers | Docker, docker-compose |
| Cloud (V2) | AWS: ECS or EC2, RDS, SQS, S3, CloudWatch |
| AI (V3) | Bedrock or Anthropic API, MCP server, Python eval harness |

## Core domain and data model (unchanged)

Customer, Meter, Usage event (unique `event_id`), Plan (tiers), Subscription, Invoice.

```
customers(id, name, email, created_at)
meters(id, code, unit, description)
plans(id, name, currency, created_at)
plan_tiers(id, plan_id, meter_id, from_qty, to_qty, unit_price_minor)
subscriptions(id, customer_id, plan_id, start_date, end_date)
usage_events(id, event_id UNIQUE, customer_id, meter_id, quantity, occurred_at, received_at)
invoices(id, customer_id, period_start, period_end, status, total_minor, UNIQUE(customer_id, period_start))
invoice_lines(id, invoice_id, meter_id, quantity, amount_minor)
```

V1 API: `POST /customers`, `GET /customers/{id}`, `POST /meters`, `GET /meters`, `POST /plans` (with tiers), `GET /plans/{id}`, `POST /subscriptions`, `POST /events`, `POST /events/batch`, `GET /customers/{id}/usage?from=&to=`, `POST /invoices/run?period=2027-01`, `GET /customers/{id}/invoices`, `GET /invoices/{id}`, `GET /health`.

---

## Phase V1: Core billing engine (Dec 21 – Feb 14)

| Week | Dates | Build |
|---|---|---|
| 1 | Dec 21–27 | Setup checklist (below). Spring Initializr project (Maven, Java 21), package structure, `GET /health`, Postgres in docker-compose, Flyway first migration. Customers + meters CRUD with validation and global error handling. Create `DECISIONS.md` and `IDEAS.md`. |
| 2 | Dec 28 – Jan 3 | JPA entities, repositories, DTOs vs entities. Plans + tiers + subscriptions APIs. Money in minor units (`long`). |
| 3 | Jan 4–10 | `POST /events` with unique `event_id`; duplicates return 200 with no double count. `POST /events/batch` (up to N events). Tests for duplicates, including a concurrent-duplicate race test. |
| 4 | Jan 11–17 | Usage aggregation query (SUM per customer, meter and period). Indexes and `EXPLAIN`. `GET /customers/{id}/usage`. Written rules for late events and UTC billing periods. |
| 5 | Jan 18–24 | Pricing engine as plain Java (no Spring) with unit tests at every boundary. Invoice generation job; `UNIQUE(customer_id, period_start)` makes re-runs safe. |
| 6–7 | Jan 25 – Feb 7 (trip, lighter) | REST Assured API test suite. Testcontainers integration tests. GitHub Actions: build and test on every push. Learning-only side item: Kubernetes basics (read, run locally with kind or minikube). |
| 8 | Feb 8–14 | Dockerfile for the app; full docker-compose (app + db). Seed data script. README with architecture diagram, how to run and 5 design decisions with trade-offs. 3-minute demo video. Pin the repo on GitHub. |

**V1 done when** (original, unchanged):

- [ ] All endpoints above work and are covered by REST Assured tests
- [ ] Sending the same event twice never double-charges (test proves it)
- [ ] Re-running the invoice job for the same month never creates a second invoice (test proves it)
- [ ] Tier pricing has unit tests at each boundary (0, last free unit, first paid unit, slab edges)
- [ ] `docker compose up` runs everything; CI is green
- [ ] README explains what it does, the architecture diagram, 5 design decisions and their trade-offs

**Interview talking points:** why a DB unique constraint beats an "if exists" check; why money is stored in minor units; why the invoice job is safe to re-run; how it was tested (unit + integration + API tests in CI).

---

## Phase V2: Production backend on AWS (Feb 15 – Mar 14)

| Week | Dates | Build |
|---|---|---|
| 9 | Feb 15–21 | Deploy V1 on AWS: EC2 or ECS + RDS Postgres, IAM roles, **billing alarm on day 1**. GitHub Actions deploys main. |
| 10 | Feb 22–28 | Async ingestion: `POST /events` writes to SQS; a consumer stores events. Retries with backoff and a dead-letter queue. Outbox pattern for invoice-created notifications. |
| 11 | Mar 1–7 | Redis cache for usage reads. OpenTelemetry tracing, CloudWatch metrics and alarms. Terraform or CDK for the whole stack. |
| 12 | Mar 8–14 | k6 load test (events/sec); fix the first bottleneck you find. Deliberate memory-leak investigation write-up (JVM heap, OOMKilled). One incident-style post-mortem. Kubernetes basics: run MeterForge locally on a cluster. |

**V2 done when** (original, unchanged):

- [ ] The whole stack comes up from one Terraform/CDK command and deploys from GitHub Actions
- [ ] Events flow through SQS; a poisoned message lands in the DLQ instead of blocking the queue
- [ ] You have a number: "handles X events/sec at p95 latency Y ms" (measured, never invented)
- [ ] One written incident-style post-mortem (real or deliberate bug): what broke, how you found it, the fix

**Interview talking points:** at-least-once delivery and why idempotency makes it safe; outbox pattern; what you alarm on; one bottleneck found under load and how it was fixed.

---

## Phase V3: AI layer (Mar 15 – Mar 28)

| Week | Dates | Build |
|---|---|---|
| 13 | Mar 15–21 | LLM gateway inside MeterForge (one place for model calls, retries, cost tracking). AI usage billed by tokens as a new meter. MCP server exposing usage, invoices and metrics as tools. First agent that answers "why did customer C's bill jump this month?" |
| 14 | Mar 22–28 | **MeterForge Ops Agent:** reads metrics and traces via MCP, diagnoses a usage spike or failed invoice job, proposes a fix, waits for human approval. Eval suite (promptfoo or a Python harness) scoring every run, with cost per run tracked. Deployed on AWS. |

**V3 done when** (original, unchanged):

- [ ] The Ops Agent handles at least 3 scripted incident scenarios correctly, measured by the eval suite
- [ ] Every agent step is traced; risky actions need human approval
- [ ] Blog post published explaining the architecture (written Mar 29–31)

**Interview talking points:** workflow vs agent and where each was chosen; tool design; how evals caught a regression; cost and latency limits. The agent reads facts the deterministic engine produced; it never calculates billing.

---

## Phase V4: Polish and interviews (Mar 29–31, plus a weekly slot from Week 8)

- 3-minute demo video of the full system (billing + Ops Agent)
- Architecture diagram updated; README reads like a design doc
- Blog post for V3
- From Week 8, one 30-minute weekly slot to practise explaining MeterForge as a 15-minute system-design answer
- Optional, as in the original: one open-source contribution in a library used (Spring, Testcontainers, REST Assured); do it after Mar 31 if time is short

---

## Milestone calendar

| Date | Milestone |
|---|---|
| Jan 10 | Idempotent event ingestion proven |
| Jan 24 | Pricing engine and re-runnable invoices proven |
| **Feb 14** | **V1 done** |
| Mar 14 | **V2 done** (AWS, async, observability, load-test number) |
| Mar 28 | **V3 done** (Ops Agent plus evals) |
| Mar 31 | V4 polish, blog post, final demo |

If behind, slip these dates in the same order. Do not drop a feature, and never drop the tests that prove the six hard problems.

---

## Setup checklist (software to install)

**Needed from Week 1 (V1)**

| Software | Why | Notes |
|---|---|---|
| JDK 21 (Eclipse Temurin) | Locked language version | Java 17 alone is not enough |
| Maven 3.9+ | Build tool | Or use the Maven wrapper generated by Spring Initializr |
| Docker Desktop | Postgres, Testcontainers, compose | Must be running before tests |
| Git + GitHub account | Version control, repo, CI | |
| IntelliJ IDEA | IDE | Community edition is enough |
| A REST client (curl, Postman or Bruno) | Manual API checks | Optional; REST Assured covers automated tests |
| A Postgres client (DBeaver or psql) | Inspect data, `EXPLAIN` | Optional; Postgres itself runs in Docker |

**Needed from the trip weeks / V2 (Week 6 onward)**

| Software | Why |
|---|---|
| Python 3.11+ | Eval harness (V3) |
| AWS account + AWS CLI v2 | Deployment (set a billing alarm before anything else) |
| Terraform (or AWS CDK, which needs Node.js LTS) | Infrastructure as code |
| k6 | Load testing |
| kubectl + kind or minikube | Kubernetes basics |
| VisualVM or JDK Flight Recorder (bundled with the JDK) | JVM heap and profiling |

**Needed from V3**

| Software | Why |
|---|---|
| Anthropic API key or AWS Bedrock model access | LLM gateway and agent |
| Node.js LTS | promptfoo, if used for evals |
| An MCP client for testing | Check the MCP server |
| OBS Studio (or any screen recorder) | Demo videos |
| draw.io or Mermaid | Architecture diagrams |

---

## Rules (unchanged)

1. Write the core logic yourself. AI explains and reviews; it does not write the pricing engine or idempotency logic.
2. Small commits, every block. One block = at least one commit.
3. Test as you go; every feature ships with tests.
4. Keep `DECISIONS.md`: what you chose, what you rejected, why.
5. Scope lock: new ideas go into `IDEAS.md`.
6. Finished beats perfect.
