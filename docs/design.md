# Design doc

Due for review with Paritosh Uncle on Dec 13, 2026. About 5 pages in total; each owner writes their own part during week 2 (Dec 7 to 13). Start from the drafts already in the repo: `proto/`, `docs/openapi.yaml` and decision records 0004 to 0009.

## 1. Overview and architecture (all)

One diagram of the six services, Kafka, PostgreSQL and the two chains, and what calls what. Three rules: only the payments service writes money; no payout leaves without a risk score and two human signatures; nothing settles until its block is finalized.

## 2. Interfaces between tracks (all)

1. Payments API (A): `docs/openapi.yaml`, `POST /payments` with `Idempotency-Key`, `GET /payments/{id}`, wallet registration.
2. Risk check (C, called by A): `proto/stablecoin/v1/risk.proto`, allow, deny or review with score and reasons.
3. `payments.events` (A, read by B and C): `payment_events.proto`.
4. `chain.transfers` (B, read by A): `chain_transfers.proto`, seen, finalized or withdrawn.
5. `payouts.submitted` (C, read by A): `payouts.proto`.
6. `recon.results` (B, read by A and the dashboard): `recon.proto`.
7. Balance snapshot (A, read by B): `ledger.proto`, for proof of reserves.
8. Approvals API (C, dashboard): `docs/openapi.yaml`.

## 3. Track A: payments core, platform and AI assistant (Zenish)

- Payment states and allowed moves (decision 0005), drawn as a state diagram
- Ledger accounts: Customer balance, Payouts held, Platform wallet per chain, Fee revenue, Suspense; the entry for every event
- Idempotency keys, outbox and consumer inbox (decision 0008)
- Hash-chained ledger and the verify endpoint (January)
- Crash points to test, and the TLA+ invariants (January)
- AI assistant: read-only tools, evaluation set, prompt-injection test (January)

## 4. Track B: chain, settlement and security (Palak)

- Token functions and roles; permit and transferWithAuthorization (January)
- Deposit attribution: registered wallets, then CREATE2 forwarders (decision 0006)
- Indexer: seen, finalized, withdrawn; reorg detection by parent hash; finality per chain
- Reconciliation matching rules and the mismatch report
- Proof of reserves as a Merkle sum tree (decision 0009)
- Approval page with browser-wallet signing; red-team tests from Track C's threat model

## 5. Track C: risk and approvals (Krishna)

- Risk rules and limits, review queue, kill switch
- Model features, shadow mode and how the threshold is chosen
- Approval and signing flow; the signer holds no owner key (decision 0007)
- Threat model of the signing path (one page, STRIDE), and the red-team attacks it implies

## 6. Open questions

- Gradle or Maven for the payments service?
- Payout fee: 0.50 flat, or none?
- How long a payout may wait for approvals before it expires?
- Project name?
