# 0010: Lighter Track C to fit availability

- Status: Accepted
- Date: Dec 8, 2026
- Owner: Zenish

## Context

Krishna has less time for the project than Zenish and Palak, who can both take a heavier load.

## Decision

Track C keeps risk (rules, review queue, kill switch, ML model in shadow mode, Travel Rule) and the signer with its Approvals API. The AI assistant moves to Zenish (Track A), with the Helm charts and Grafana panels for risk and signer. The red-team tests and the browser-wallet approval page move to Palak (Track B). Proof of reserves stays with Palak (decision 0009).

## Consequences

Krishna's January ends with the report chapter after Jan 17. If Krishna finds more time, the AI assistant evaluation is the first piece to hand back. Review rotation does not change.
