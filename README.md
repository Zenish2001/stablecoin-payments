# Stablecoin Payments Platform

A production-style stablecoin payments platform: five services and the smart contracts, in five languages (Java, Go, Python, TypeScript, Solidity), joined by Kafka and gRPC and deployed on Kubernetes. An API takes payment requests, checks risk, collects two on-chain approvals, settles a test stablecoin on Sepolia and Base Sepolia, records every step in a hash-chained double-entry ledger, reconciles the ledger with both chains, and publishes a proof of reserves.

The project name is a placeholder; the team picks the final name at kickoff.

## Status

| Milestone | Date |
| --- | --- |
| Kickoff | Dec 6, 2026 |
| Design review | Dec 13, 2026 |
| Stubbed payment runs end to end | Dec 27, 2026 |
| Version 1 release | Jan 6, 2027 |
| Feature freeze | Jan 28, 2027 |
| Version 2 release, final demo | Jan 31, 2027 |

## Repository layout

| Folder | What lives there | Track |
| --- | --- | --- |
| `services/payments/` | Payments API, state machine, double-entry ledger, outbox (Java 25, Spring Boot 4) | A |
| `services/chain/` | Chain indexer, reconciler, proof of reserves (Go, go-ethereum) | B |
| `contracts/` | Test stablecoin, deposit forwarders, reserve root (Solidity, Foundry) | B |
| `web/` | Dashboard (Next.js, viem): shell, chain, reserves and approval pages; payments pages | B, A |
| `services/risk/` | Risk check: rules, sanctions, ML score (Python, gRPC) | C |
| `services/signer/` | Safe 2-of-3 execution and Approvals API (Python) | C |
| `services/assistant/` | Pointer only: the assistant lives in `services/payments` (Spring AI 2.0, decision 0011) | A |
| `proto/` | Protobuf for every interface, checked by Buf | Shared |
| `docs/` | Design doc, `openapi.yaml`, decision records | Shared |
| `deploy/` | OpenTelemetry config, Helm charts, Terraform | A |
| `docker-compose.yml` | Local stack: PostgreSQL 18, Kafka, OpenTelemetry collector, Jaeger | A |

## Tracks and owners (confirm at kickoff)

| Track | Owner | Hard problem |
| --- | --- | --- |
| A. Payments core, platform and AI assistant (heavy) | Zenish | Every payment is processed effectively once and the ledger is provably untampered, even when a service crashes |
| B. Chain, settlement and security (heavy) | Palak | Two chains, the ledger and the published reserves always agree, even through reorganizations; red-team tests prove the safeguards hold |
| C. Risk and approvals (light, to fit availability) | Krishna | No payout leaves without a risk score and two human signatures, and a hacked service cannot change that |

## Getting started

You need JDK 25 (Temurin), Go, Python with uv, Node.js 22, Foundry, Docker, Git and the GitHub CLI (`gh`). Everyone installs all of them, because everyone reviews another track.

```
git clone https://github.com/Zenish2001/stablecoin-payments.git
cd stablecoin-payments
cp .env.example .env      # fill in your own test values; never commit .env
docker compose up -d      # PostgreSQL, Kafka (+ topics), OpenTelemetry collector, Jaeger
docker compose ps         # postgres and kafka healthy, kafka-init exited 0
```

| Local service | Address |
| --- | --- |
| PostgreSQL | `localhost:5432` (user and database `payments`) |
| Kafka | `localhost:9092` |
| OTLP traces | `localhost:4317` (gRPC), `localhost:4318` (HTTP) |
| Jaeger UI | http://localhost:16686 |

Each service's README says how to build and test it once its skeleton exists (week 3, Dec 14 to 20).

## How we work

Read [CONTRIBUTING.md](CONTRIBUTING.md) before your first pull request. In short: `main` always works, every task gets its own short branch, and every change goes through a reviewed pull request with passing CI.

## Rules that never change

- Money is a whole number in the token's smallest unit (6 decimals). Never floating point.
- Every ledger entry's debits equal its credits; balances come only from entries.
- Only the payments service writes money.
- No payout is signed without a risk check and two approvals, neither from the requester; the signer holds no owner key.
- Nothing settles until its block is finalized.
- Test keys only, kept in `.env`. Never a real wallet, never a key in code.
- No language model ever does ledger math.
