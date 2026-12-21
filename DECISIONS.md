# Decisions

One entry per design choice: what was chosen, what was rejected, why.

## 001: Spring Boot 4.2 on Java 21 (2026-12-21)

- **Chosen:** Spring Boot 4.2.1, Java 21, Maven (with wrapper).
- **Rejected:** Spring Boot 3.x, which the original plan locked in.
- **Why:** chosen by the owner; Boot 4 is the current line (Spring Framework 7, Hibernate 7, Jackson 3). Newer starters are modular (`spring-boot-starter-webmvc`, per-starter `-test` modules), and Testcontainers is on 2.x.
- **Trade-off:** fewer tutorials and Stack Overflow answers than Boot 3. Check the Boot 4 docs first when something looks different.

## 002: Postgres on host port 5433 (2026-12-21)

- **Chosen:** map the container to 5433 on the host.
- **Rejected:** the default 5432.
- **Why:** another Postgres already runs on this machine on 5432. Inside Compose it is still 5432.

## 003: Plain JDK HttpClient in the first integration tests (2026-12-21)

- **Chosen:** JDK `HttpClient` against the real app and a Testcontainers Postgres.
- **Rejected:** REST Assured for now.
- **Why:** REST Assured is a planned deliverable for weeks 6-7; the first tests only needed a few calls and no extra dependencies. Swap it in then.

## 004: Meter code and unit are immutable (2026-12-21)

- **Chosen:** a meter's `code` and `unit` cannot change after creation.
- **Why:** changing them would silently reinterpret usage already ingested against that meter.

## 005: Plans and tiers store shape only; pricing semantics are deferred (2026-12-22)

- **Chosen:** `POST /plans` validates that each tier is well formed (`fromQty >= 0`, `toQty` empty or greater than `fromQty`, price >= 0), that its meter exists, and that the same meter and `fromQty` are not declared twice.
- **Deferred:** whether tiers are graduated or volume-based, whether `toQty` is inclusive, and whether bands may overlap or leave gaps.
- **Why:** those rules are the pricing engine (week 5), which the owner writes. Storing bands without interpreting them keeps the schema from baking in a pricing decision.

## 006: Money in minor units, quantities as whole numbers (2026-12-22)

- **Chosen:** `unit_price_minor` is a `bigint` of minor currency units (paise, cents); `from_qty` and `to_qty` are `bigint`; currency is a 3-letter uppercase ISO code, checked in both the API and the database.
- **Rejected:** `double`/`float` (rounding errors), `BigDecimal` columns for prices.
- **Trade-off:** fractional prices below one minor unit, and fractional quantities (for example 0.5 GB), are not representable. If needed, meter in a smaller unit (MB instead of GB) or revisit before the pricing engine.

## 007: Plan names are unique; subscriptions use calendar dates (2026-12-22)

- **Chosen:** a unique constraint on `plans.name`; subscriptions use `LocalDate` for `start_date` and optional `end_date` (end must not be before start).
- **Why:** unique names keep lookups unambiguous in a single-operator V1. Time zones and the exact definition of a billing period are decided with the invoice job, not at subscription creation.

## 008: Branch-per-change workflow (2026-12-22)

- **Chosen:** every change goes on a short-lived branch and reaches `main` through a pull request. Branch names are `feature/`, `fix/`, `refactor/`, `docs/` or `chore/` followed by a short topic. Commit messages follow Conventional Commits (`feat:`, `fix:`, `refactor:`, `docs:`, `chore:`, `test:`).
- **Rejected:** committing straight to `main`.
- **Why:** each PR is one reviewable unit, `main` stays green (`./mvnw verify` passes), and the history reads as a changelog. One block of work is at least one commit, as the plan requires.
- **Merging:** the owner merges. Squash-and-merge keeps one commit per PR on `main`.

## 009: Idempotent ingestion with INSERT ... ON CONFLICT DO NOTHING (2026-12-22)

- **Chosen:** `UsageEventWriter` stores an event with one statement, `INSERT ... ON CONFLICT (event_id) DO NOTHING`, and treats "0 rows inserted" as a duplicate. The guarantee is the `UNIQUE(event_id)` index.
- **Rejected:**
  - *Check, then insert* (`existsByEventId` then `save`): two concurrent requests can both see "absent" and both insert, so usage is double-counted. At best one fails with a constraint error; at worst the check was the only guard.
  - *Insert and catch the unique-violation exception:* works, but in Postgres a failed statement aborts the surrounding transaction, so a duplicate inside a batch would poison the events after it unless every event gets its own `REQUIRES_NEW` transaction.
- **Why:** the existence check and the insert are one atomic step decided by the database, so it stays correct under concurrency (tested with 50 simultaneous identical requests) and a duplicate is a normal return value, not an error.
- **Atomicity:** one event is the unit. A batch is not all-or-nothing, but every event is idempotent, so a client that gets a failure can safely resend the whole batch; stored events come back as `DUPLICATE`. Validation and reference checks run for the whole batch first, so a malformed batch stores nothing.
- **HTTP:** `201` when stored, `200` for a duplicate (as the plan specifies); batches always return `200` with a per-event status.
- **Known gap, first write wins:** if the same `eventId` is sent again with a different payload (say a different quantity), it is reported as a duplicate and the stored values are kept. That is the right behaviour for a retry, but it would hide a client that reuses ids by mistake. Detecting a payload mismatch is parked in `IDEAS.md`.

## 010: Time, billing periods and late events (2026-12-22)

- **Event time decides the period.** Usage belongs to the period containing `occurredAt` (when it happened), not `receivedAt` (when we heard about it). Both are stored.
- **All times are UTC instants.** The API takes ISO-8601 timestamps; an offset such as `+05:30` is converted to UTC. A billing period is a calendar month in UTC.
- **Periods are half-open: `[from, to)`.** An event exactly at `from` is included, exactly at `to` is excluded, so adjacent periods never overlap or leave a gap and an event is in exactly one period.
- **Ingestion never rejects an event for being late.** Rejecting would silently lose billable usage. (Future-dated events are also accepted for now.)
- **Usage queries always aggregate by event time**, so a late event is counted in the period it belongs to. For example an event dated 30 November that arrives on 22 December appears in November's usage.
- **Invoices will be immutable snapshots (week 5).** An event that arrives after its period's invoice was generated does not rewrite that invoice; the invoice job will carry it forward as a separate late-usage adjustment on the next invoice. This rule is decided here and implemented with the invoice job.
- **Rejected:** attributing usage by `receivedAt` (simple, but the same activity lands in different months depending on network delays) and per-customer time zones (deferred; the plan says store UTC and define the period per customer later).

## 011: Aggregation index (2026-12-22)

- **Chosen:** `(customer_id, meter_id, occurred_at) INCLUDE (quantity)` (migration V4).
- **Why:** measured on 1M rows, the usage query dropped from a median of 58.7 ms (parallel sequential scan) to 1.1 ms (index-only scan). Details and trade-offs in `docs/performance/usage-aggregation.md`.

