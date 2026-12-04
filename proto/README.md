# Interfaces (shared; Zenish is steward)

Protobuf for every interface between services, checked by Buf in CI (`buf lint`, and `buf breaking` against main). These are **drafts for the Dec 13 design review**: each owner corrects their own file during week 2.

| File | Interface | Owner |
| --- | --- | --- |
| `money.proto` | Amount (string of digits, 6 decimals) and Chain | All |
| `risk.proto` | 2. Risk check, gRPC | C |
| `payment_events.proto` | 3. `payments.events` | A |
| `chain_transfers.proto` | 4. `chain.transfers` | B |
| `payouts.proto` | 5. `payouts.submitted` | C |
| `recon.proto` | 6. `recon.results` | B |
| `ledger.proto` | 7. Balance snapshot, gRPC | A |

Interfaces 1 and 8 (REST) are in `docs/openapi.yaml`. Post in the group chat before changing any file here, and add a decision record for any change after Dec 13.

```
npx @bufbuild/buf lint proto
```
