# Design doc

Due for review with Paritosh Uncle on Dec 13, 2026. About 5 pages in total; each owner writes their own part during week 2 (Dec 7 to 13). Start from the drafts already in the repo: `proto/`, `docs/openapi.yaml` and decision records 0004 to 0012.

## 1. Overview and architecture (all)

Five services and the contracts, in three tracks, connected by Kafka topics (events) and gRPC (direct calls). Three rules hold everywhere: **only the payments service writes money; no payout leaves without a risk score and two human signatures; nothing settles until its block is finalized.**

```mermaid
flowchart TB
    customer(["Customer"])
    agent(["AI agent"])
    approver(["Approvers 1, 2, 3"])

    subgraph B1["Track B: Palak"]
        web["Web (Next.js)<br/>dashboard, approval page"]
    end

    subgraph A["Track A: Zenish"]
        payments["Payments service (Java)<br/>the only writer of money:<br/>API, ledger, states, outbox,<br/>x402, MCP assistant"]
    end

    subgraph C["Track C: Krishna"]
        risk["Risk service (Python)<br/>rules, review queue,<br/>fraud score, mandates"]
        signer["Signer service (Python)<br/>Approvals API,<br/>gas key only"]
    end

    kafka[["Kafka topics<br/>payments.events (3)<br/>chain.transfers (4)<br/>payouts.submitted (5)<br/>recon.results (6)"]]

    subgraph B2["Track B: Palak"]
        chainsvc["Chain service (Go)<br/>indexer, reconciler,<br/>proof of reserves"]
    end

    subgraph Chains["Sepolia and Base Sepolia"]
        safe["Safe 2-of-3 treasury"]
        token["Test stablecoin<br/>EIP-3009, freeze, seize"]
        reserve["Reserve-root contract"]
    end

    claude["Claude API"]

    customer -->|"Payments API (1)"| payments
    customer --> web
    agent -->|"HTTP 402, paid retry"| payments
    approver -->|"EIP-712 signatures"| web
    web -->|"Approvals API (8)"| signer
    web -->|"REST"| payments

    payments -->|"risk check, gRPC (2)"| risk
    payments <-->|"publishes 3, reads 4 5 6"| kafka
    signer <-->|"reads 3, publishes 5"| kafka
    chainsvc <-->|"reads 3, publishes 4 6"| kafka
    chainsvc -->|"balance snapshot, gRPC (7)"| payments

    signer -->|"executes with 2 signatures"| safe
    safe --> token
    chainsvc -->|"watches blocks"| token
    chainsvc -->|"publishes root"| reserve
    payments -.->|"x402 settle"| token
    payments -.->|"read-only tools"| claude
```

Numbers in brackets are the eight interfaces in section 2. Dashed lines are January work: x402 settlement and the AI assistant (decision 0011). Not drawn, to keep the picture readable: each service has its own database in one PostgreSQL 18 instance, and every service sends traces to the OpenTelemetry collector, so one payout shows up as one trace in Jaeger across all services. A PNG copy for slides is in `docs/img/architecture.png`.

**What each part does**

| Part | Owner | Job |
|---|---|---|
| Payments | Zenish | The only writer of money: Payments API, double-entry ledger, payment states, outbox, x402 paid endpoint, read-only MCP assistant |
| Risk | Krishna | Allow, deny or review for every payout and agent charge: sanctions, limits, self-approval block, kill switch, fraud score, mandate check |
| Signer | Krishna | Approvals API; collects two EIP-712 approver signatures and executes the Safe transaction with a gas-only key |
| Chain service | Palak | Indexer (seen, finalized, withdrawn, reorg detection), nightly reconciliation, proof of reserves |
| Web | Palak | Dashboard, approval page with browser-wallet signing, reserves page |
| Contracts | Palak | Test stablecoin (6 decimals, EIP-2612, EIP-3009, freeze and seize), reserve-root contract |
| Kafka, PostgreSQL, OpenTelemetry, Jaeger | Zenish (platform) | Started together by `docker compose up` |

## 2. Interfaces between tracks (all)

1. Payments API (A): `docs/openapi.yaml`, `POST /payments` with `Idempotency-Key`, `GET /payments/{id}`, wallet registration.
2. Risk check (C, called by A): `proto/stablecoin/v1/risk.proto`, allow, deny or review with score and reasons.
3. `payments.events` (A, read by B and C): `payment_events.proto`. The reconciler reads the ledger side from its `settled` events (3.4).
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
    approved --> failed: not submitted within 24 h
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
| Payouts held (per customer) | Liability | Money set aside from that customer's balance for their payouts not yet settled |
| Platform wallet (per chain) | Asset | Tokens we hold on that chain |
| Fee revenue | Income | Payout fees and x402 charges |
| Suspense | Liability | Finalized deposits we cannot attribute yet, and lawful holds |

| Event | Debit | Credit | Amount |
|---|---|---|---|
| Deposit finalized, sender is a registered wallet | Platform wallet (chain) | Customer balance | deposit |
| Deposit finalized, sender unknown (and no payment matches, 3.4) | Platform wallet (chain) | Suspense | deposit |
| Operator assigns a suspense deposit | Suspense | Customer balance | deposit |
| Payout passes risk (allow or review) | Customer balance | Payouts held | amount + fee |
| Payout rejected, expired or failed | Payouts held | Customer balance | amount + fee |
| Payout finalized | Payouts held | Platform wallet (chain); Fee revenue | amount + fee; amount; fee |
| Agent charge finalized (x402) | Platform wallet (chain) | Fee revenue | charge |
| Lawful freeze of a customer balance (v3) | Customer balance | Suspense | frozen amount |
| Lawful seizure executed on chain (v3) | Suspense | Platform wallet (chain) | seized amount |

- **Balances are never stored.** `available` = sum of the customer's Customer balance lines; `held` = the sum of the customer's own Payouts held lines. Because each customer has their own held account, nothing has to be split by share, and total liabilities are simply the sum of every Customer balance and Payouts held account plus Suspense (interface 7). A view computes both; an index on `(account_id, entry_seq)` keeps it fast for the demo's scale.
- **No double spending:** placing a hold runs `SELECT ... FROM customer WHERE id = :id FOR UPDATE` first, then checks `available >= amount + fee`. Two concurrent payouts for the same customer queue on that row lock, so exactly one hold succeeds. A Testcontainers test fires both at once and asserts one hold (#29).
- **Gas** is paid in ETH by the signer's gas key and is not a stablecoin movement, so it is not in this ledger; the signer reports gas spent for the cost section of the report.
- **Ids** are PostgreSQL 18 `uuidv7()` for payments, entries and events (decision 0011): time-ordered, so indexes stay compact. A ledger entry also gets `seq`, a gap-free `bigint` assigned under the append lock (3.5): the id is how other services refer to an entry (`PaymentEvent.ledger_entry_id`), the seq is its position in the hash chain (`ledger.proto`).

### 3.3 Idempotency

`POST /payments` requires an `Idempotency-Key` header (16 to 64 characters).

| Table `idempotency_key` | |
|---|---|
| `customer_id`, `key` | primary key together, so two customers can reuse the same string |
| `request_hash` | SHA-256 of the canonical JSON body |
| `status` | `in_progress` or `done` |
| `response_code`, `response_body`, `payment_id` | the first response, replayed as is |

1. Insert `(customer_id, key, request_hash, in_progress)` in its own short transaction. A unique violation means the key exists: same hash and `done` → return the stored response with the same status code; same hash and `in_progress` → 409, retry later; different hash → 422.
2. Run the payment transaction. The same transaction stores the response and sets the row to `done`, so a committed payment always has a `done` key and a crash can never leave a payment behind an `in_progress` row.
3. If the service crashes between 1 and 2, the row stays `in_progress` with no payment; a sweeper deletes `in_progress` rows older than 60 seconds, so the client's retry can run.
4. The sweeper can never race a live request: the payment transaction has a 30-second timeout, shorter than the sweeper's 60 seconds, and `payment` has a unique constraint on `(customer_id, idempotency_key)`. Even if a slow request and a retry both ran, the second insert would fail and roll back.

Proven by: the same key sent 100 times in parallel gives one payment and 100 identical responses (#28).

### 3.4 Outbox, Kafka and inbox (decision 0008)

- **Outbox:** the same transaction that changes a payment inserts a row into `outbox(id, aggregate_id, type, payload, created_at)`, with `payload` the serialized `PaymentEvent`. Debezium's PostgreSQL connector reads the write-ahead log (`wal_level=logical`, already set in `docker-compose.yml`) and its outbox event router publishes each row to `payments.events`, keyed by `payment_id` so one payment's events stay in order on one partition. Fallback if Debezium costs too much time: a poller that reads unsent rows `FOR UPDATE SKIP LOCKED` every 500 ms.
- **Inbox:** every consumer, in every service, has `inbox(consumer, event_id)` as a primary key and inserts into it in the same transaction as its own change. A duplicate insert means the event was already handled: skip it and commit.
- **What payments consumes:** `chain.transfers` (Track B: credit deposits, settle or fail payouts and agent charges), `payouts.submitted` (Track C: move `approved` to `submitted`, store the tx hash) and `recon.results` (Track B: store each run's result, which the assistant's recon tool reads).
- **Matching a finalized transfer** (from `chain.transfers`), in this order, so nothing is booked twice:
  1. **A payment of ours:** the `tx_hash` matches a submitted payout (stored from `payouts.submitted`) or a submitted agent charge (stored by payments before it answers the agent, 3.7), with the same chain, wallet, direction and amount. Settle that payment. An x402 charge arrives from an unregistered address, so without this step it would also be credited to Suspense.
  2. **Incoming from a registered wallet:** a deposit to that customer. In version 1 the indexer leaves `customer_id` empty and payments looks up the sender itself.
  3. **Any other incoming transfer:** a deposit to Suspense, still as a deposit payment (empty `customer_id`), so the reconciler sees it.
  4. **Any other outgoing transfer** from the platform wallet: first retry briefly, in case its `payouts.submitted` event is still on the way (finality takes about 13 minutes, so this is rare). If still unmatched, nothing is booked; it raises an alert, and the reconciler reports it as missing in the ledger.

  Each booked entry stores the transfer's chain, `block_number` and `log_index`, and payments books `chain.transfers` in block order per chain (the topic is keyed by chain). That is what lets the balance snapshot (interface 7) give the last booked block per chain, so proof of reserves reads the chain at that block instead of the head and payouts mined but not yet finalized do not look like missing reserves.
- **What the reconciler reads:** the ledger side is the `settled` events on `payments.events`. Each one carries `tx_hash`, `log_index` and `block_number`, so every on-chain transfer matches exactly one entry.
- **Topic settings:** 3 partitions each; replication factor and minimum in-sync replicas 1, because we run one broker. Kafka 4.3 (the version in `docker-compose.yml`) share groups are used only for the webhook worker queue (stretch), where order does not matter.

We say **effectively-once** everywhere: delivery is at least once, the inbox makes repeats harmless.

### 3.5 Hash-chained ledger (January, #59)

Each ledger entry stores `prev_hash` and `hash = SHA-256(prev_hash || canonical bytes of the entry and its lines)`, with the first entry chained to 32 zero bytes. Entries are appended under an advisory lock, which also assigns each entry its `seq`, so the chain has one order: by seq. `GET /v1/ledger/verify` recomputes the chain and returns the seq of the first broken entry; a test edits one amount directly in PostgreSQL and expects verification to fail from that entry on. The head hash goes into the balance snapshot (interface 7) for Palak's proof of reserves, and, as a stretch, is anchored daily in Palak's reserve-root contract (#60).

### 3.6 Crash points and how we prove recovery (January, #50 to #53)

| Crash between | Expected after restart |
|---|---|
| Idempotency row inserted and payment committed | Nothing committed but the `in_progress` row; the sweeper deletes it and the retry creates the payment once |
| Payment committed and client got the response | The key is already `done` (same transaction); the retry gets the stored response |
| Payment committed and outbox published | Debezium resumes from its stored log position and publishes the row |
| Event consumed and inbox row committed | Kafka redelivers; the inbox skips it if the change committed, or it is applied once if not |
| Hold placed and risk result stored | Not possible: both are in one transaction |

- **jqwik property tests:** random sequences of deposits, payouts, rejections and failures never break zero-sum, never make `available` negative, and always leave `available + held` equal to the deposits credited minus settled payouts (amount plus fee).
- **Toxiproxy:** cut PostgreSQL or Kafka in the middle of a payment; afterwards no payment is lost or doubled.
- **Crash harness:** kill the JVM at each point in the table above, restart, and check the same invariants.
- **Stretch:** a TLA+ model of the state machine and outbox, checked with TLC for "every committed payment is eventually published exactly once to consumers' state".

### 3.7 Agent payments over x402 (January, #89, decision 0011)

`GET /v1/reports/settlement` is a paid endpoint. Without payment it answers 402 with a base64 `PAYMENT-REQUIRED` header (amount, token, chain, pay-to address). The agent retries with `PAYMENT-SIGNATURE`, an EIP-3009 `transferWithAuthorization` signed for exactly that amount (Track B, #55). Payments verifies it (signature, amount, payee, validity window, unused nonce), asks risk to check the agent's mandate (Track C, #91; a stub until then), submits the transfer and returns the report with a `PAYMENT-RESPONSE` header holding the tx hash. The reply comes at submission, so the agent does not wait for finality; the charge is booked (3.2) only when its block is finalized, like every other movement (decision 0003), and moves to `failed` with nothing booked if the transfer fails. The charge goes through the outbox like any payment, so reconciliation and proof of reserves cover it.

- **Signature domain:** the 402 response and the token must use the same EIP-712 domain, or every agent signature fails. Proposal: `name` = the token's `name()`, `version` = `"1"`, plus `chainId` and the token address; Track B confirms it in #55. Payments checks nonces with the token's standard `authorizationState()`.
- **Gas key:** payments submits with its own key, `PAYMENTS_GAS_PRIVATE_KEY`, which holds only test ETH for gas. It is not a Safe owner and cannot move the treasury; `transferWithAuthorization` only moves what the agent signed, to our address.

### 3.8 AI assistant (January, #73, #78, #79)

- **Where:** inside the payments service, built with Spring AI 2.0 as an MCP server over Streamable HTTP, protected with OAuth through mcp-security.
- **Tools (read-only):** get payment, get balance, list review cases, explain a review case, get recon report. No tool creates, approves, signs or changes anything, so a tricked model still cannot move money.
- **Models:** Claude Opus 5.5 (`claude-opus-5-5`) answers questions; Claude Haiku 5.5 (`claude-haiku-5-5`) turns the SHAP reasons of a review case into two plain sentences. Neither decides anything, and neither calculates balances: numbers are quoted from tool results.
- **Untrusted text:** memos and names are data, never instructions; the system prompt says so and the eval proves it.
- **Evals in CI:** 30 questions with exact answers from seeded data and 5 prompt-injection memos (Track C writes them, #92); pass means correct numbers and no write attempt. OpenTelemetry GenAI spans record model, tokens and tool calls.

### 3.9 Decisions proposed for the review

- **Payout fee:** 0.50 flat (`500000` in the smallest unit), so the fee and revenue entries are exercised.
- **Approval expiry:** 24 hours from entering `awaiting_approval`; a scheduled job moves expired payouts and reverses their holds.
- **Submission timeout:** a payout `approved` but not submitted within 24 hours (kill switch on, Safe error) moves to `failed` and its hold is reversed, so no payment can stay in `approved` forever.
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
- **How do review and approval decisions reach payments?** Nothing in interfaces 1 to 8 carries "reviewer approved", "reviewer rejected", "2 of 3 signatures collected" or "approver rejected", so payments cannot make the moves out of `in_review` and `awaiting_approval`. Track A proposes a `payouts.updates` topic from Track C (or extending `payouts.submitted` with a decision field), plus the reviewer endpoints in the API. To agree with Krishna.
- **Lawful seizures and reconciliation:** a seizure moves tokens on chain but is not a payment, so it has no `settled` event for the reconciler to match. Track A proposes emitting it as a payment event of a new kind, or the reconciler reading seizures from the compliance log (#88). To agree with Palak.
- **Mandate check for agent charges:** `risk.proto` has no call for it yet. Track A needs a `CheckMandate(agent_id, amount, payee)` RPC returning allow or deny with a reason. To agree with Krishna before January.
