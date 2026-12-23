# Contracts (Track B, Palak)

Solidity, Foundry, OpenZeppelin.

| Contract | Does | When |
| --- | --- | --- |
| Test stablecoin | ERC-20 with 6 decimals, mint, burn, pause, blocklist | Version 1 |
| Gasless deposits | EIP-2612 `permit` and EIP-3009 `transferWithAuthorization` on the token | Jan 7 to 10 (stretch) |
| Deposit forwarder factory | CREATE2: one deposit address per customer, known before it is deployed; sweeps to the platform wallet | Jan 11 to 17 |
| Reserve root | Stores the proof-of-reserves Merkle sum root and the daily ledger head hash | Jan 11 to 24 |

The Safe 2-of-3 wallet is the standard Safe deployment, not our own contract.

Created in week 3 (Dec 14 to 20). From this folder:

```
forge init --force --no-git .
forge install OpenZeppelin/openzeppelin-contracts
```

Run `forge init` with `--no-git` because this folder is already inside the team repository. Tests run on a local Anvil chain; Sepolia and Base Sepolia are only for the demo. Target: 100% line coverage, fuzz and invariant tests, a clean Slither run by Jan 10.
