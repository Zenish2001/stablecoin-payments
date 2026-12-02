# 0002: Money as whole numbers

- Status: Proposed (confirm at kickoff)
- Date: Dec 1, 2026
- Owner: Zenish

## Context

Floating-point numbers cannot represent most decimal amounts exactly.

## Decision

Store every amount as a whole number in the token's smallest unit (6 decimals, like USDC): `NUMERIC` in PostgreSQL, `BigInteger` in Java, `uint256` on-chain.

## Consequences

No rounding errors, and amounts match the chain exactly. Display code divides by 10^6 only when showing amounts to people.
