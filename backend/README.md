# Backend (Tracks A, B and C)

One Spring Boot application (Java 21, Spring Boot 3) with four modules:

| Module | Track | Does |
| --- | --- | --- |
| `payments` | A | Payments API, idempotency keys, payment states, outbox |
| `ledger` | A | Double-entry accounts, entries and lines; balances from entries |
| `chain` | B | Chain listener (web3j), finalized transfers, nightly reconciliation |
| `risk` | C | Sanctions screening, limits, approvals, delegation check, kill switch, signer |

Created in week 3 (Dec 14 to 20) from Spring Initializr (start.spring.io) with Java 21, Spring Web, Spring Data JPA, PostgreSQL Driver, Flyway and Testcontainers. Pick Gradle or Maven at kickoff; CI works with either.
