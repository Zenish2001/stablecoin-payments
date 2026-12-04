# AI assistant (Track C, Krishna), January

An MCP server with read-only tools over payments, the ledger and reconciliation results, plus an LLM agent that explains any payment in plain words.

- Read-only: no tool can create, approve or change anything.
- It never calculates balances; it quotes the ledger's own numbers.
- Evaluated on 30 questions with expected answers; the score goes in the report.
- Payment memos and names are untrusted data: a test plants instructions in a memo and checks the agent ignores them.
