# 0005: Hold the balance when risk passes

- Status: Proposed (confirm at kickoff)
- Date: Dec 4, 2026
- Owner: Zenish

## Context

In the Dec 1 plan the customer balance moved only after two approvals. Two payouts waiting for approval at the same time could then both be approved against the same balance.

## Decision

As soon as the risk check returns allow or review, one entry moves amount plus fee from Customer balance to Payouts held. Rejection, expiry or on-chain failure reverses it; a finalized payout moves it to the platform wallet of that chain and to Fee revenue. The hold uses a row lock on the customer so two concurrent requests cannot both pass the balance check.

| Event | Debit | Credit |
| --- | --- | --- |
| Payout passes risk | Customer balance | Payouts held |
| Rejected, expired or failed | Payouts held | Customer balance |
| Finalized | Payouts held | Platform wallet (chain), Fee revenue |

## Consequences

No double spending, proven by a concurrent integration test for version 1. Payout states become: received, in_review, awaiting_approval, approved, submitted, settled, rejected, expired, failed.
