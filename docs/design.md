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

The payments service (`services/payments`, Java 25, Spring Boot 4, PostgreSQL 18) is the only component that writes money. Everything in this section exists to make one promise checkable by tests: **every payment is processed effectively once, the ledger always balances, nothing is lost in a crash, and nobody can edit the ledger unnoticed.**

### 3.1 Payment states (decision 0005)

A payment only moves forward. Each move is one database transaction holding the state change, its ledger entry (if any) and its outbox row, so the three can never disagree.

```mermaid
stateDiagram-v2
    [*] --> received: POST /payments
    received --> rejected: risk deny
    received --> in_review: risk review (hold placed)
    received --> awaiting_approval: risk allow (hold placed)
    in_review --> awaiting_approval: reviewer approves
    in_review --> rejected: reviewer rejects
    awaiting_approval --> approved: 2 of 3 signatures
    awaiting_approval --> rejected: approver rejects
    awaiting_approval --> expired: no 2 signatures in 24 h
    approved --> submitted: signer sends the Safe transaction
    submitted --> settled: transfer finalized on chain
    submitted --> failed: reverted, or dropped by a reorg
    rejected --> [*]
    expired --> [*]
    settled --> [*]
    failed --> [*]
```

- **Deposits** use a short path: `received` when the indexer reports the transfer as seen, `settled` when it is finalized, `failed` if it is withdrawn by a reorg before finality. Only `settled` books money (decision 0003).
- **Agent charges** (x402, decision 0011): `received` when a valid payment signature arrives, `rejected` if verification or the mandate check fails, then `submitted` and `settled` like a payout.
- **Enforcement:** the allowed moves live in one `PaymentStateMachine` class; an update is `UPDATE payment SET state = :next, version = version + 1 WHERE id = :id AND state = :expected`. Zero rows updated means another worker moved it first, and the transaction rolls back. Each move increments `version`, which is copied into `PaymentEvent.version` so consumers can drop stale events.

### 3.2 Ledger accounts and every entry

Double entry: every ledger entry has two or more lines whose debits equal their credits. This is checked twice, in code before insert and by a deferred database constraint trigger at commit, so a bug in either place is still caught.

| Account | Kind | Meaning |
|---|---|---|
| Customer balance (per customer) | Liability | What we owe the customer and they can spend |
| Payouts held | Liability | Money set aside for payouts not yet settled |
| Platform wallet (per chain) | Asset | Tokens we hold on that chain |
| Fee revenue | Income | Payout fees and x402 charges |
| Suspense | Liability | Finalized deposits we cannot attribute yet, and lawful holds |

| Event | Debit | Credit | Amount |
|---|---|---|---|
| Deposit finalized, sender is a registered wallet | Platform wallet (chain) | Customer balance | deposit |
| Deposit finalized, sender unknown | Platform wallet (chain) | Suspense | deposit |
| Operator assigns a suspense deposit | Suspense | Customer balance | deposit |
| Payout passes risk (allow or review) | Customer balance | Payouts held | amount + fee |
| Payout rejected, expired or failed | Payouts held | Customer balance | amount + fee |
| Payout finalized | Payouts held | Platform wallet (chain); Fee revenue | amount + fee; amount; fee |
| Agent charge finalized (x402) | Platform wallet (chain) | Fee revenue | charge |
| Lawful freeze of a customer balance (v3) | Customer balance | Suspense | frozen amount |
| Lawful seizure executed on chain (v3) | Suspense | Platform wallet (chain) | seized amount |

- **Balances are never stored.** `available` = sum of the customer's Customer balance lines; `held` = the customer's share of Payouts held. A view computes both; an index on `(account_id, entry_id)` keeps it fast for the demo's scale.
- **No double spending:** placing a hold runs `SELECT ... FROM customer WHERE id = :id FOR UPDATE` first, then checks `available >= amount + fee`. Two concurrent payouts for the same customer queue on that row lock, so exactly one hold succeeds. A Testcontainers test fires both at once and asserts one hold (#29).
- **Gas** is paid in ETH by the signer's gas key and is not a stablecoin movement, so it is not in this ledger; the signer reports gas spent for the cost section of the report.
- **Ids** are PostgreSQL 18 `uuidv7()` for payments, entries and events (decision 0011): time-ordered, so indexes stay compact.

### 3.3 Idempotency

`POST /payments` requires an `Idempotency-Key` header (16 to 64 characters).

| Table `idempotency_key` | |
|---|---|
| `customer_id`, `key` | primary key together, so two customers can reuse the same string |
| `request_hash` | SHA-256 of the canonical JSON body |
| `status` | `in_progress` or `done` |
| `response_code`, `response_body`, `payment_id` | the first response, replayed as is |

1. Insert `(customer_id, key, request_hash, in_progress)` in its own short transaction. A unique violation means the key exists: same hash and `done` → return the stored response with the same status code; same hash and `in_progress` → 409, retry later; different hash → 422.
2. Run the payment transaction; on commit, store the response and set `done`.
3. If the service crashes between 1 and 2, the row stays `in_progress`; a sweeper releases rows older than 60 seconds that have no payment, so the client's retry can run.

Proven by: the same key sent 100 times in parallel gives one payment and 100 identical responses (#28).

### 3.4 Outbox, Kafka and inbox (decision 0008)

- **Outbox:** the same transaction that changes a payment inserts a row into `outbox(id, aggregate_id, type, payload, created_at)`, with `payload` the serialized `PaymentEvent`. Debezium's PostgreSQL connector reads the write-ahead log (`wal_level=logical`, already set in `docker-compose.yml`) and its outbox event router publishes each row to `payments.events`, keyed by `payment_id` so one payment's events stay in order on one partition. Fallback if Debezium costs too much time: a poller that reads unsent rows `FOR UPDATE SKIP LOCKED` every 500 ms.
- **Inbox:** every consumer, in every service, has `inbox(consumer, event_id)` as a primary key and inserts into it in the same transaction as its own change. A duplicate insert means the event was already handled: skip it and commit.
- **What payments consumes:** `chain.transfers` (Track B: credit deposits, settle or fail payouts and agent charges) and `payouts.submitted` (Track C: move `approved` to `submitted`, store the tx hash).
- **Topic settings:** 3 partitions each; replication factor and minimum in-sync replicas 1, because we run one broker. Kafka 4.2 share groups are used only for the webhook worker queue (stretch), where order does not matter.

We say **effectively-once** everywhere: delivery is at least once, the inbox makes repeats harmless.

### 3.5 Hash-chained ledger (January, #59)

Each ledger entry stores `prev_hash` and `hash = SHA-256(prev_hash || canonical bytes of the entry and its lines)`, with the first entry chained to 32 zero bytes. Entries are appended under an advisory lock so the chain has one order. `GET /v1/ledger/verify` recomputes the chain and returns the first broken entry; a test edits one amount directly in PostgreSQL and expects verification to fail from that entry on. The head hash goes into the balance snapshot (interface 7) for Palak's proof of reserves, and, as a stretch, is anchored daily in Palak's reserve-root contract (#60).

### 3.6 Crash points and how we prove recovery (January, #50 to #53)

| Crash between | Expected after restart |
|---|---|
| Idempotency row inserted and payment committed | Sweeper frees the key; the retry creates the payment once |
| Payment committed and outbox published | Debezium resumes from its stored log position and publishes the row |
| Event consumed and inbox row committed | Kafka redelivers; the inbox skips it if the change committed, or it is applied once if not |
| Hold placed and risk result stored | Not possible: both are in one transaction |

- **jqwik property tests:** random sequences of deposits, payouts, rejections and failures never break zero-sum, never make `available` negative, and always leave `available + held` equal to the deposits credited minus settled payouts (amount plus fee).
- **Toxiproxy:** cut PostgreSQL or Kafka in the middle of a payment; afterwards no payment is lost or doubled.
- **Crash harness:** kill the JVM at each point in the table above, restart, and check the same invariants.
- **Stretch:** a TLA+ model of the state machine and outbox, checked with TLC for "every committed payment is eventually published exactly once to consumers' state".

### 3.7 Agent payments over x402 (January, #89, decision 0011)

`GET /v1/reports/settlement` is a paid endpoint. Without payment it answers 402 with a base64 `PAYMENT-REQUIRED` header (amount, token, chain, pay-to address). The agent retries with `PAYMENT-SIGNATURE`, an EIP-3009 `transferWithAuthorization` signed for exactly that amount (Track B, #55). Payments verifies it (signature, amount, payee, validity window, unused nonce), asks risk to check the agent's mandate (Track C, #91; a stub until then), submits the transfer with a gas key, books an agent charge (3.2) and returns the report with a `PAYMENT-RESPONSE` header holding the tx hash. The charge goes through the outbox like any payment, so reconciliation and proof of reserves cover it.

### 3.8 AI assistant (January, #73, #78, #79)

- **Where:** inside the payments service, built with Spring AI 2.0 as an MCP server over Streamable HTTP, protected with OAuth through mcp-security.
- **Tools (read-only):** get payment, get balance, list review cases, explain a review case, get recon report. No tool creates, approves, signs or changes anything, so a tricked model still cannot move money.
- **Models:** Claude Opus 5.5 (`claude-opus-5-5`) answers questions; Claude Haiku 5.5 (`claude-haiku-5-5`) turns the SHAP reasons of a review case into two plain sentences. Neither decides anything, and neither calculates balances: numbers are quoted from tool results.
- **Untrusted text:** memos and names are data, never instructions; the system prompt says so and the eval proves it.
- **Evals in CI:** 30 questions with exact answers from seeded data and 5 prompt-injection memos (Track C writes them, #92); pass means correct numbers and no write attempt. OpenTelemetry GenAI spans record model, tokens and tool calls.

### 3.9 Decisions proposed for the review

- **Payout fee:** 0.50 flat (`500000` in the smallest unit), so the fee and revenue entries are exercised.
- **Approval expiry:** 24 hours from entering `awaiting_approval`; a scheduled job moves expired payouts and reverses their holds.
- **Build tool:** Gradle with the Kotlin DSL (decision 0012).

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

- ~~Gradle or Maven for the payments service?~~ Gradle with the Kotlin DSL (decision 0012).
- Payout fee: 0.50 flat, or none? (Track A proposes 0.50, section 3.9)
- How long a payout may wait for approvals before it expires? (Track A proposes 24 hours, section 3.9)
- Project name?
