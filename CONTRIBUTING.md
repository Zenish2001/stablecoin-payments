# How we work

`main` always works. Every task gets its own short branch (1 to 3 days), a pull request, one review from another track, and passing CI before it merges.

## Review rotation

| Author | Reviewer |
| --- | --- |
| Zenish | Palak |
| Palak | Krishna |
| Krishna | Zenish |

Review within 24 hours. Never merge your own pull request without an approval.

## For every task

1. Start from a fresh `main`:

   ```
   git switch main
   git pull
   git switch -c feat/12-ledger-posting
   ```

   Branch names: `feat/<issue number>-<short-name>`, or `fix/...`, `docs/...`, `test/...`.

2. Commit in small steps with clear messages, for example `Add ledger posting with zero-sum check`.

3. Push and open the pull request:

   ```
   git push -u origin feat/12-ledger-posting
   gh pr create --fill
   ```

   Write `Closes #12` in the description so the task closes on the board when it merges.

4. After approval and green CI:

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

## Avoiding conflicts

- Each track works in its own folders: Track B in `contracts/` and the `chain` module, Track C in the `risk` module, Track A in the `ledger` and `payments` modules.
- Shared files need a heads-up in the group chat before you change them: the backend build file, `docker-compose.yml`, the OpenAPI spec in `docs/`.
- Name database migrations by timestamp, for example `V20261221_1030__create_ledger.sql`, so two people never pick the same version number.
- Keep pull requests small: a few hundred changed lines at most.

## Decisions

Anything that changes an interface between tracks gets a short file in `docs/decisions/` (copy `0000-template.md`) and a mention in the weekly sync.
