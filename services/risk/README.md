# Risk service (Track C, Krishna)

Python, FastAPI, gRPC, uv, pytest; XGBoost and SHAP from January.

Serves `RiskService.CheckPayout` (interface 2, `proto/stablecoin/v1/risk.proto`): allow, deny or review, with a score, reasons and versions.

Version 1 rules: sanctions screening, per-customer limits, delegation check (EIP-7702 delegated destinations), self-approval block, kill switch. January: the XGBoost anomaly score runs in shadow mode first (logged, never denies), with SHAP reasons, a model card and a precision and recall report; Travel Rule fields required at 3,000.00 or more.

Created in week 3 (Dec 14 to 20) with `uv init`, starting as an allow-all stub so Track A can integrate on day one.
