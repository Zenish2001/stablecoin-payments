# Signer and approvals (Track C, Krishna)

Python. Executes approved payouts through a Safe 2-of-3 wallet and serves the Approvals API (interface 8, `docs/openapi.yaml`).

- The Safe's three owners are the approver keys. This service holds **no owner key**, only a gas key.
- It collects two EIP-712 signatures over the Safe transaction hash, rejects a signature from the payout's requester, and calls `execTransaction`.
- While the kill switch is on it refuses everything.
- It publishes `payouts.submitted` (interface 5) with the transaction hash.

The red-team tests Palak writes in January prove that this service alone, or with one approver, cannot move money.
