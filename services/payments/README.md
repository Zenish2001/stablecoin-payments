# Payments service (Track A, Zenish)

Java 25, Spring Boot 4, PostgreSQL 18 (Flyway), Kafka. The only service that writes money.

| Owns | Interface |
| --- | --- |
| Payments API: `POST /payments` with `Idempotency-Key`, `GET /payments/{id}`, wallet registration | 1, `docs/openapi.yaml` |
| Payment state machine, double-entry ledger, outbox | 3, `payments.events` |
| Balance snapshots for proof of reserves | 7, `LedgerService` |
| Reads `chain.transfers`, `payouts.submitted`, `recon.results` through an inbox table | 4, 5, 6 |

Created in week 3 (Dec 14 to 20) from start.spring.io: Java 25, Spring Boot 4, Spring Web, Spring Data JDBC or JPA, PostgreSQL Driver, Flyway, Testcontainers, Spring for Apache Kafka, gRPC client. Build: Gradle with the Kotlin DSL and a committed wrapper (decision 0012).

Rules for this folder:

- Every state change is one database transaction: payment row, ledger entry, outbox row.
- A ledger entry whose lines do not sum to zero is rejected by the code and by a database check.
- Balances are always computed from entries; there is no stored balance column to drift.
- Each entry stores the SHA-256 of the previous entry (hash-chained ledger, January).
- Migrations are named by timestamp: `V20261221_1030__create_ledger.sql`.
