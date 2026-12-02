# Design doc

Due for review with Paritosh Uncle on Dec 13, 2026. About 3 pages total; each owner writes their own part.

## 1. Overview and architecture (all)

One diagram of all parts and what calls what.

## 2. Interfaces between tracks (all)

1. Payments API (A): `POST /payments` with an `Idempotency-Key` header, `GET /payments/{id}`. Full spec in `docs/openapi.yaml`.
2. Ledger (A): `post(entry)` rejects any entry whose lines do not sum to zero.
3. Risk check (C, called by A): `check(payment)` returns allow, deny or review, with reasons.
4. Chain events (B, read by A): transaction hash, log index, from, to, amount, block number, once finalized.
5. Signer (C): signs only payments approved by someone other than the requester; refuses everything while the kill switch is on.

## 3. Track A: ledger and payments API (Zenish)

- Payment states and allowed moves
- Ledger accounts, and the entries for deposit, payout approved, payout settled, payout failed
- Idempotency and outbox design

## 4. Track B: chain and settlement (Palak)

- Token functions and roles
- Listener design and finality
- Reconciliation matching rules and the mismatch report

## 5. Track C: risk and compliance (Krishna)

- Risk rules and limits
- Approval and signing flow, kill switch
- Threat model of the signing path (one page)

## 6. Open questions
