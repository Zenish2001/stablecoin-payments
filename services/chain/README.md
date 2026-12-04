# Chain services (Track B, Palak)

Go and go-ethereum. One Go module with three commands:

| Command | Does | Interface |
| --- | --- | --- |
| `cmd/indexer` | Follows Sepolia (and Base Sepolia from Jan 11), publishes each token transfer when seen, again when finalized, and as withdrawn if a reorganization drops it; detects reorgs by parent hash | 4, `chain.transfers` |
| `cmd/reconciler` | Nightly: matches every on-chain transfer to exactly one ledger entry and compares wallet balances | 6, `recon.results` |
| `cmd/reserves` | Builds the proof-of-reserves Merkle sum tree from a ledger snapshot, publishes the root on-chain, serves each customer's proof (January) | reads 7 |

Created in week 3 (Dec 14 to 20): `go mod init` here, then an indexer that prints new Sepolia blocks. Tests run against local Anvil chains, never a testnet. Finality rules live in config per chain, never hard-coded.
