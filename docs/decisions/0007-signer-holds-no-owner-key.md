# 0007: The signer holds no Safe owner key

- Status: Proposed (confirm at kickoff)
- Date: Dec 4, 2026
- Owner: Krishna

## Context

If the signer service held Safe owner keys, one compromised service could approve and send payouts by itself, and the 2-of-3 rule would protect nothing.

## Decision

The Safe's three owners are three approver test keys. Approvers sign the Safe transaction hash (EIP-712) in the dashboard or with a script. The signer collects two signatures, refuses one from the payout's requester, refuses everything while the kill switch is on, and calls `execTransaction` with a gas-only key that is not an owner.

## Consequences

A hacked signer can delay payouts but cannot move money; a red-team test proves it. Approvers need a way to sign: a script in version 1, a browser wallet in January.
