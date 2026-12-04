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

## Update for plan v2 (Dec 4, 2026)

The indexer now publishes a transfer when seen, again when finalized, and as withdrawn if a reorganization drops it (interface 4). Only finalized transfers move money in the ledger, so this decision still holds; "seen" events are for fast feedback on the dashboard. Finality rules live in config per chain, because Base Sepolia finality depends on its batches reaching Ethereum.
