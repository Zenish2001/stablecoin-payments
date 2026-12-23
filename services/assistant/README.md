# AI assistant (moved into services/payments in plan v3)

Decision 0011 moves the assistant into the payments service, built with Spring AI 2.0 (MCP over Streamable HTTP, OAuth through mcp-security). This folder stays only as a pointer; the code lives in `services/payments`.

- Read-only MCP tools: get payment, get balance, list review cases, explain a review case, get recon report. No tool can create, approve, sign or change anything.
- The agent runs on Claude Opus 5.5 (`claude-opus-5-5`) with prompt caching; a Claude Haiku 5.5 (`claude-haiku-5-5`) explainer turns SHAP reasons into two plain sentences for approvers. Neither decides anything.
- It never calculates balances; it quotes the ledger's own numbers.
- Evals in CI: 30 questions with expected answers and 5 prompt-injection memos; the score goes in the PR and the report.
- Payment memos and names are untrusted data, never instructions.
