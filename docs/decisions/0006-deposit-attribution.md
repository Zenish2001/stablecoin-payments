# 0006: How a deposit finds its customer

- Status: Proposed (confirm at kickoff)
- Date: Dec 4, 2026
- Owner: Palak

## Context

An ERC-20 transfer carries no memo or reference, so a deposit to one shared platform wallet cannot be credited to anyone.

## Decision

Version 1: customers register the wallets they send from (`POST /customers/{id}/wallets`); a finalized transfer from a registered wallet to a platform wallet credits that customer. January: a CREATE2 deposit forwarder factory gives each customer their own deposit address, derived from the customer id and known before deployment; a sweeper moves funds to the platform wallet. Anything unmatched is credited to a Suspense account until an operator assigns it.

## Consequences

Every finalized deposit credits exactly one customer or Suspense, which is a version 1 definition-of-done row. Sweeps cost gas, tracked in the gas book.
