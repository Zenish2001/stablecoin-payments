# Stablecoin Payments Platform

A stablecoin payments platform: an API takes payment requests, moves a test stablecoin on Sepolia, records every payment in a double-entry ledger, reconciles that ledger with the blockchain every night, and checks risk before any money moves.

The project name is a placeholder; the team picks the final name at kickoff, and the repository can be renamed then.

## Status

| Milestone | Date |
| --- | --- |
| Kickoff | Dec 6, 2026 |
| Design review | Dec 13, 2026 |
| Version 1 release | Jan 6, 2027 |
| Version 2 release (all upgrades) | Jan 31, 2027 |

## Repository layout

| Folder | What lives there | Track |
| --- | --- | --- |
| `contracts/` | Test stablecoin (Solidity, Foundry, OpenZeppelin) | B |
| `backend/` | One Spring Boot app with modules: `payments`, `ledger`, `chain`, `risk` | A, B, C |
| `docs/` | Design doc and decision records | All |
| `infra/` | Deployment scripts (later) | All |
| `docker-compose.yml` | Local stack; for now just PostgreSQL | All |

## Tracks and owners (confirm at kickoff)

| Track | Owner | Owns |
| --- | --- | --- |
| A. Ledger and payments API | Zenish | Double-entry ledger, payments API, idempotency, payment states, outbox; integration lead |
| B. Chain and settlement | Palak | Test stablecoin, Sepolia deployment, chain listener, nightly reconciliation |
| C. Risk and compliance | Krishna | Sanctions screening, limits, approval rules, delegation check, kill switch, signer |

## Getting started

You need JDK 21, Docker, Foundry, Git and the GitHub CLI (`gh`).

```
git clone <repo url>
cd stablecoin-payments
cp .env.example .env      # fill in your own values; never commit .env
docker compose up -d      # starts PostgreSQL on port 5432
```

The backend and contracts projects are created in week 3 (Dec 14 to 20); their own README files will say how to build and test them.

## How we work

Read [CONTRIBUTING.md](CONTRIBUTING.md) before your first pull request. In short: `main` always works, every task gets its own short branch, and every change goes through a reviewed pull request with passing CI.

## Rules that never change

- Money is a whole number in the token's smallest unit (6 decimals). Never floating point.
- Every ledger entry's debits equal its credits; balances come only from entries.
- No payout is signed without a risk check and an approval by someone other than the requester.
- Test keys only, kept in `.env`. Never a real wallet, never a key in code.
- No language model ever does ledger math.
