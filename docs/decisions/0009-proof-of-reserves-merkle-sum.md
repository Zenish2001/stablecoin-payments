# 0009: Proof of reserves as a Merkle sum tree, owned by Track B

- Status: Proposed (confirm at kickoff)
- Date: Dec 4, 2026
- Owner: Palak

## Context

A plain Merkle tree of balances proves inclusion but not that the total is right: an operator could hide liabilities. Track C also had four services, including the ML model and the AI assistant.

## Decision

Track B builds proof of reserves: a Merkle sum tree where each node holds the hash and the sum of its children, built from a ledger balance snapshot (interface 7). The root and total are published to the reserve-root contract; each customer can verify their own leaf on the dashboard. The total must be at most the on-chain reserves across both chains.

## Consequences

Liabilities cannot be understated without a customer noticing. Track B gains a large piece of work and Track C loses one; Track B's dashboard pages are shared out to balance it.
