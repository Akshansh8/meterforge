-- Serves the per-customer, per-meter usage aggregation (GET /customers/{id}/usage):
-- equality on customer_id and meter_id, range on occurred_at, and quantity carried in the index so the
-- query is answered by an index-only scan. Measured on 1M rows: see docs/performance/usage-aggregation.md.
create index idx_usage_events_customer_meter_time
    on usage_events (customer_id, meter_id, occurred_at) include (quantity);
