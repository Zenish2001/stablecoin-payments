# 0003: Settle only finalized transfers

- Status: Proposed (confirm at kickoff)
- Date: Dec 1, 2026
- Owner: Palak

## Context

A recent block can be replaced by a chain reorganization, which would undo a transfer we already counted.

## Decision

The chain listener reports a transfer only once its block is finalized (the RPC's `finalized` block tag).

## Consequences

Version 1 needs almost no reorganization handling. Settlement waits until the block is finalized, roughly 13 minutes on Ethereum; that is fine for this project, and the January reorg replay tests check the edge cases.
