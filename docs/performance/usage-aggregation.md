# Usage aggregation: indexing and EXPLAIN

Query behind `GET /customers/{id}/usage`: total quantity and event count per meter for one customer over a
half-open event-time range.

```sql
select e.meter_id, m.code, m.unit, cast(sum(e.quantity) as bigint), count(*)
from usage_events e
join meters m on m.id = e.meter_id
where e.customer_id = :customerId
  and e.occurred_at >= :from and e.occurred_at < :to
group by e.meter_id, m.code, m.unit
order by m.code;
```

## Setup

- Local Docker, PostgreSQL 16, default settings; a scratch database, since dropped.
- 1,000,000 events, 200 customers, 5 meters, `occurred_at` uniformly random over 365 days.
- Query: one customer, one calendar month (June 2026); the customer had 416 events in that month.
- `EXPLAIN (ANALYZE, BUFFERS)`, 5 runs each, all data in memory (every buffer was a cache hit; cold-disk
  behaviour was not measured).

## Results

| | Before | After |
|---|---|---|
| Indexes on `usage_events` | primary key, unique `event_id` | plus `(customer_id, meter_id, occurred_at) INCLUDE (quantity)` |
| Plan | Parallel Seq Scan over all 1M rows (filter removed ~1M rows) | Index Only Scan, 0 heap fetches |
| Execution time, 5 runs (ms) | 41.7, 46.6, 58.7, 89.6, 96.5 | 0.4, 0.9, 1.1, 1.1, 2.3 |
| Median | **58.7 ms** | **1.1 ms** |
| Buffers touched | about 14,300 | 25 |
| Index size | n/a | 65 MB (table: 112 MB) |

Roughly a 50x improvement at the median. Timings on a laptop are noisy, hence the spread; the buffer counts
(14,300 versus 25) are the stable signal.

## Why this index

- `customer_id` and `meter_id` are equality filters or grouping keys, `occurred_at` is the range, so the
  index order lets Postgres jump to one customer's one-meter-one-period slice.
- `INCLUDE (quantity)` stores the summed column in the index, so no table (heap) access is needed.
  The plan probes the index once per meter (5 meters).
- A plain `(customer_id, occurred_at)` index was not measured; it would also help but must visit the table
  for `meter_id` and `quantity`.

## Trade-offs

- The index costs 65 MB per million rows and makes every insert slightly slower (it is one more structure to
  update). Ingestion has its own unique index on `event_id`, which is what idempotency relies on.
- This helps one customer over a bounded period. A customer with tens of millions of events in a month, or
  an "all customers" report, would still scan a lot; pre-aggregated rollups would be the next step (parked in
  `IDEAS.md`), but only if measurements show it is needed.
