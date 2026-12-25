# Payments service (Track A, Zenish)

Java 25, Spring Boot 4, PostgreSQL 18 (Flyway), Kafka. The only service that writes money.

| Owns | Interface |
| --- | --- |
| Payments API: `POST /payments` with `Idempotency-Key`, `GET /payments/{id}`, wallet registration | 1, `docs/openapi.yaml` |
| Payment state machine, double-entry ledger, outbox | 3, `payments.events` |
| Balance snapshots for proof of reserves | 7, `LedgerService` |
| Reads `chain.transfers`, `payouts.submitted`, `recon.results` through an inbox table | 4, 5, 6 |

Java 25, Spring Boot 4.2, Spring Data JDBC (plain SQL, so every ledger query is visible), Flyway, Testcontainers. Build: Gradle 9 with the Kotlin DSL and the committed wrapper (decision 0012).

## Run it

Needs JDK 25 and Docker.

```bash
./gradlew test       # starts a real PostgreSQL 18 in Docker and runs every test
./gradlew bootRun    # needs PostgreSQL from docker compose (repo root: docker compose up -d postgres)
```

Or run it with everything else from the repo root: `docker compose up --build`. It builds `services/payments/Dockerfile` from the repo root (the gRPC code is generated from the shared `proto/` folder) and connects to PostgreSQL, the OpenTelemetry collector and the risk service.

Health check: http://localhost:8080/actuator/health. Traces: http://localhost:16686 (Jaeger), service `payments`; the trace id is also in every log line. Settings come from environment variables: `DATABASE_URL`, `DATABASE_USER`, `POSTGRES_PASSWORD`, `PORT`, `OTEL_EXPORTER_OTLP_ENDPOINT`, `RISK_GRPC_TARGET` (default `localhost:9090`), `RISK_DEADLINE` (default `2s`; past it, the risk check fails closed).

Rules for this folder:

- Every state change is one database transaction: payment row, ledger entry, outbox row.
- A ledger entry whose lines do not sum to zero is rejected by the code and by a database check.
- Balances are always computed from entries; there is no stored balance column to drift.
- Each entry stores the SHA-256 of the previous entry (hash-chained ledger, January).
- Migrations are named by timestamp: `V20261221_1030__create_ledger.sql`.
