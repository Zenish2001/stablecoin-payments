# Contracts (Track B)

The test stablecoin: an ERC-20 with 6 decimals, mint, burn, pause and a blocklist, built with Foundry and OpenZeppelin and deployed on Sepolia.

Created in week 3 (Dec 14 to 20). From this folder:

```
forge init --force --no-git .
forge install OpenZeppelin/openzeppelin-contracts
```

Run `forge init` with `--no-git` because this folder is already inside the team repository. Tests run on a local Anvil chain; Sepolia is only for the demo.
