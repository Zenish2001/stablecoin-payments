# How we work

`main` always works. Every task gets an issue, its own short branch (1 to 3 days), a pull request, one review from another track, and passing CI before it merges. The full process with every command is in the team process document.

## Review rotation

| Author | Reviewer |
| --- | --- |
| Zenish (Track A) | Palak |
| Palak (Track B) | Krishna |
| Krishna (Track C) | Zenish |

Review within 24 hours; after 48 hours anyone can review. Never merge your own pull request without an approval.

## For every task

1. Create the issue and put it on the board:

   ```
   gh issue create --title "Ledger posting with zero-sum check" --assignee @me
   ```

2. Start from a fresh `main`:

   ```
   git switch main
   git pull
   git switch -c feat/12-ledger-posting
   ```

   Branch names: `feat/<issue number>-<short-name>`, or `fix/...`, `docs/...`, `test/...`.

3. Commit in small steps with clear messages, for example `Add ledger posting with zero-sum check`. Run the tests before every push.

4. Push and open the pull request:

   ```
   git push -u origin feat/12-ledger-posting
   gh pr create --fill
   ```

   Fill in the template and write `Closes #12` so the task closes on the board when it merges.

5. After approval and green CI:

   ```
   gh pr merge --squash --delete-branch
   git switch main
   git pull
   ```

## If main changed while you were working

```
git fetch origin
git rebase origin/main
git push --force-with-lease
```

## Who works where

| Track | Folders |
| --- | --- |
| A, Zenish | `services/payments/`, `services/assistant/`, `deploy/`, `docker-compose.yml`, `.github/`, `web/` (payments pages) |
| B, Palak | `contracts/`, `services/chain/`, `web/` (shell, chain, reconciliation, reserves and approval pages), red-team tests |
| C, Krishna | `services/risk/`, `services/signer/` |

Palak writes the Dockerfiles, Helm charts and Grafana panels for the chain services; Zenish writes them for every other service, including risk and signer, so Krishna's lighter track stays on risk and signing.

Shared files need a heads-up in the group chat before you change them: `proto/`, `docs/openapi.yaml`, `docker-compose.yml`, `.github/workflows/ci.yml`.

## Rules

- Name database migrations by timestamp, for example `V20261221_1030__create_ledger.sql`.
- Keep pull requests small: a few hundred changed lines at most.
- Every Kafka consumer keeps an inbox table and skips event ids it has handled.
- Anything that changes an interface between tracks gets a file in `docs/decisions/` (copy `0000-template.md`) and a mention in the Sunday sync.
- Feature freeze on Jan 28, 2027: after that, only fixes, tests, docs and the demo.
