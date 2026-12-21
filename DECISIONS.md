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

## 012: Pricing model, graduated tiers (2026-12-22)

- **Graduated, not volume.** Each unit is charged at the price of the tier it falls in. Crossing a boundary changes the price of only the units beyond it. Example: "first 1,000 free, then 10 each": 1,000 units cost 0, 1,001 units cost 10 (not 10,010).
- **Boundary rule.** A tier `(fromQty = a, toQty = b)` prices units `a+1` through `b`. So `toQty` of one tier equals `fromQty` of the next, and the unit at the boundary belongs to the lower tier. The plan's "1,000 free" and "the 1,001st unit costs 10" fall out of this directly.
- **Valid schedule per meter:** first tier starts at 0, no gaps, no overlaps, last tier open-ended. Enforced when a plan is created (400 with the reason), so invoicing never meets a bad plan. This tightened week 2's shape-only validation; one existing test used a gap and was corrected.
- **Money:** whole minor units as `long`, no division so no rounding. Exact arithmetic: an overflow throws and the invoice is refused (409), never silently wrong.
- **Rejected:** volume pricing (cliff at each boundary, surprising bills) and flat per-meter prices only (cannot express the plan's own example). Volume could be added later as a per-plan option.
- The engine is plain Java (`PricingEngine`), 18 unit tests including a unit-by-unit reference implementation checked for every quantity 0-1500.

## 013: Invoices and the invoice job (2026-12-22)

- **One invoice per customer per UTC calendar month**, enforced by `UNIQUE (customer_id, period_start)`. Generation is `INSERT ... ON CONFLICT DO NOTHING`; if it inserts nothing, the existing invoice is returned (200; 201 only for the call that created it). Re-runs and concurrent runs (tested with 20 threads) cannot produce a duplicate invoice or duplicate lines.
- **Only finished months** can be invoiced (400 otherwise), so a total is never computed from half a month.
- **Plan used:** the customer's subscription overlapping the month, latest start date wins if several. No subscription: 409. A mid-month plan change is not split across plans (parked in IDEAS.md).
- **Missing price:** usage on a meter the plan has no tiers for refuses the invoice (409) instead of billing it as free.
- **Invoices are immutable.** Late usage for an already-invoiced month is billed as an `ADJUSTMENT` line on the next invoice generated. The adjustment is the price of the month's true total now, minus everything billed for that month so far, so repeated late events are each billed exactly once and the month's lines always add up to the price of its true total.
- **Per-customer lock:** generation takes a transaction-scoped Postgres advisory lock on the customer first. `UNIQUE (customer_id, period_start)` only stops two invoices for the *same* month; without the lock, two *different* months generated at the same time (say February and March) both saw the same unbilled late January usage and both billed it (reproduced by a test, then fixed). Different customers do not wait for each other.
- **Known limits:** a month whose plan is in a different currency than the invoice being generated is skipped for adjustment, as is a month that no longer has a subscription. A late event for a month that was never invoiced needs no adjustment, since generating that month's invoice includes it.
- **The job** (`POST /invoice-runs`) invoices every customer with a subscription in the month, each in its own transaction. A failing customer is reported as `FAILED` and does not stop or roll back the others. Running it again returns `EXISTING` for finished ones and retries the failed ones.

## 014: REST Assured API suite and CI (2026-12-22)

- **Chosen:** REST Assured 7.0.1 (with the Groovy `json-path-gpath` module, which it needs for path assertions; both verified to work on Spring Boot 4) for a black-box API suite in `src/test/java/dev/meterforge/api`: resource shapes, one parameterised test over 25 failure cases checking the `{"error": ...}` shape and status, and an end-to-end billing story (duplicates, time zones, tiers, late event, re-runnable job). Bodies are plain JSON strings, so the suite does not import the application's classes.
- **Kept:** the existing JDK-`HttpClient` integration tests (decision 003). They go deeper (concurrency, row counts in the database) and still pass; rewriting them would add risk for no new coverage. New tests use REST Assured.
- **CI:** GitHub Actions runs `./mvnw verify` on every push to `main` and every pull request, on JDK 21, using the runner's Docker for Testcontainers; test reports are uploaded when a run fails.
- **Found by writing the suite:** there was no `GET /meters/{id}` (customers and plans had one); added.
- **Dropped:** the plan's learning-only "Python and FastAPI basics" item (not needed for V1 or V2; the V3 eval harness can pick Python up when it is needed). Kubernetes basics stay as a learning item.

## 015: Docker packaging and seed data (2026-12-22)

- **Image:** two-stage Dockerfile. A JDK 21 stage builds the jar (dependencies cached in their own layer); a JRE 21 Alpine stage runs it as a non-root user with `-XX:MaxRAMPercentage=75` so the heap follows the container's memory limit. Tests are not run in the image build; CI and `./mvnw verify` do that.
- **Compose:** `docker compose up -d --build` starts PostgreSQL and the app; the app waits for a healthy database and has its own health check on `/health`. Host port is `APP_PORT` (default 8080) because 8080 is often taken.
- **Seed:** a POSIX shell script that uses only the public API, run as a Compose service under the `seed` profile (`docker compose --profile seed run --rm seed`) so it needs nothing installed beyond Docker, on any OS. It is idempotent (exits if its meter exists) and builds a story: two finished months, an invoice, late usage plus a duplicate resend, then the next invoice with its adjustment. Verified against the running stack: Acme's invoices come to 2,500 and 11,600 paise as the README says.
- **Rejected:** a SQL seed (bypasses validation and would not show the API working), a Java seeder inside the app (ships demo code in production), and a bash script run from the host (fails on Windows PowerShell).
- **Not done:** the 3-minute demo video is a manual deliverable; the README table and the seed output are the script for it.

