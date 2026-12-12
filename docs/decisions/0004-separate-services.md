# 0004: Separate services; only payments writes money

- Status: Proposed (confirm at kickoff)
- Date: Dec 4, 2026
- Owner: Zenish

## Context

Decision 0001 proposed one Spring Boot app. The team plan instead has six services in five languages, so each person owns a track and a language end to end.

## Decision

Separate services: payments (Java), chain (Go), risk, signer and assistant (Python), dashboard (Next.js), plus contracts (Solidity). They talk through Kafka events and gRPC, with schemas in `proto/`. Only the payments service writes the ledger, and each money step still commits in one database transaction inside it (payment row, ledger entry, outbox row).

## Update, Dec 8, 2026

Decision 0011 moved the assistant into the payments service, so there are now five services (payments, chain, risk, signer, dashboard) plus the contracts, still in five languages.

## Consequences

Clear ownership, and a crash elsewhere cannot corrupt money. In exchange we need the outbox, consumer inbox tables, Buf checks and end-to-end tracing, which are exactly the distributed-systems problems the project is meant to show.
