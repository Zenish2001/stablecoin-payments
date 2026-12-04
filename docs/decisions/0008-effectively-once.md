# 0008: Effectively-once processing with outbox and inbox

- Status: Proposed (confirm at kickoff)
- Date: Dec 4, 2026
- Owner: Zenish

## Context

Kafka delivers each event at least once. Exactly-once delivery across separate services and databases is not something Kafka, or any broker, can promise.

## Decision

Producers write events to an outbox table in the same transaction as the change; Debezium streams the outbox to Kafka (an outbox poller is the fallback). Every consumer keeps an inbox table of handled event ids and inserts into it in the same transaction as its own write, skipping repeats. We call the result effectively-once, in code, docs and the report.

## Consequences

Duplicates and redeliveries are harmless, which the Toxiproxy tests and the crash-point harness prove in January. Every event needs a unique id, already in every Protobuf message.
