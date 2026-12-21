# Ideas (parked, out of scope for the current phase)

Add new ideas here instead of building them. Review after each phase.

- Multi-tenancy: API clients with isolated data and hashed API keys (cross-tenant isolation tests).
- Quota enforcement with atomic counters.
- Kafka/Redpanda as the ingestion stream (the plan uses SQS in V2).
- Reject overlapping subscriptions for the same customer (needs a rule for which plan applies to a period).
- Plan versioning, so changing prices does not rewrite history for past invoices.
