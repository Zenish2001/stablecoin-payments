# 0001: One Spring Boot app with modules

- Status: Proposed (confirm at kickoff)
- Date: Dec 1, 2026
- Owner: Zenish

## Context

A payment, its ledger entries and its outbox event must succeed or fail together.

## Decision

Build one Spring Boot application with separate modules (`payments`, `ledger`, `chain`, `risk`) sharing one PostgreSQL database, instead of separate services.

## Consequences

Each payment step is one database transaction, which makes exactly-once payments realistic. Modules talk through the interfaces in the design doc, so one can be split into its own service later.
