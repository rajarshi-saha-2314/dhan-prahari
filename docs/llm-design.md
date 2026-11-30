# LLM design (ai-copilot-service)

Groq (OpenAI-compatible API) through **Spring AI 2.0.3**'s OpenAI client, which wraps the official
`openai-java` SDK — hence `spring.ai.openai.base-url=https://api.groq.com/openai/v1` (the SDK's base URL includes
`/v1`). Model from `GROQ_MODEL` (default `llama-3.3-70b-versatile`), temperature 0.1.

## Hard guardrails
| Rule | How it is enforced |
|---|---|
| No LLM on the authorization path | The copilot is a separate service; limit-engine never calls it. Only the in-process ONNX model is on the hot path. |
| LLM tools are read-only | Tools can only use `ReadOnlyHttp` (a GET-only interface) and a Kafka offset reader. `CopilotToolsReadOnlyTest` checks both structurally (fields) and behaviourally (only GETs issued). |
| LLM never publishes rules | Drafts wait in `PENDING_APPROVAL`; only `POST /copilot/rules/drafts/{id}/approve` with the human's `X-Actor` sends the rule to rules-service, which validates, versions, audits and broadcasts it. |
| Invalid output is rejected, never fixed silently | Output must be ONE JSON object passing `contracts/rule-schema.json`. One retry feeds the exact schema errors back; a second failure → `REJECTED` with reasons. Only formatting (a ```json fence) is unwrapped. |
| Tests never call Groq | All tests use a mocked `ChatModel`; the key is read only from `GROQ_API_KEY` (repo-root `.env`, gitignored) and never logged. |
| Quota protection | One summary per incident (Redis `SET NX EX`, 1 h); gateway will add ANALYST-only + rate limit on `/copilot/**` (Phase 8). |

## Rule assistant (D10, D11)
`POST /copilot/rules/draft {"request": "Cap AePS at Rs 5,000 a day"}`
1. Prompt [`prompts/rule-draft.st`](../ai-copilot-service/src/main/resources/prompts/rule-draft.st): allowed shapes,
   money in **paise**, ruleId format. Structured output only (no tools: Groq cannot combine them in one request).
2. Schema validation → optional single retry → `REJECTED` or `PENDING_APPROVAL`.
3. **Backtest** (`BacktestService`): replays the last 24 h of `txn.decisions` through the new rule with engine
   semantics (IST windows, minute velocity, denials consume nothing) → evaluated, would-deny count and rate,
   accounts affected, would-deny by IST hour, sample txnIds.
   *Data source deviation:* decisions are replayed from **Kafka** (`offsetsForTimes`, 7-day retention), not
   history-service: Cassandra is modelled per account-month, so a cross-account 24 h scan would be a full-table scan.
4. Human approves → rules-service → hot reload in every engine within seconds.

## Incident copilot (D12)
`alerts` → `IncidentDebouncer` (first alert per incidentId wins, atomically) → `IncidentAgent`: tool-calling only,
prompt [`prompts/incident.st`](../ai-copilot-service/src/main/resources/prompts/incident.st) demands tool-grounded
facts and human next steps. Tools: `liveMetrics`, `recentAlerts`, `recentRuleChanges`, `consumerLag` (Aerospike
latency tool from the brief not built). The summary + the exact tool-call trace go to `incident.summaries` →
dashboard-api SSE → Alerts page. A failed LLM call releases the debounce key so the next alert can retry.

## Resilience & audit
- 429 / transient errors: the `openai-java` SDK retries with backoff and honours `Retry-After`; after that the
  call fails → 503 (`CopilotUnavailableException`) for drafts, or a released debounce key for incidents.
- Every call is recorded in `LlmCallLog` (purpose, model, prompt summary, tool calls, outcome, latency, tokens):
  `GET /copilot/llm-calls`.
