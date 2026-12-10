# 4. Bound Each Ask With Tool-Call Limits, Model Timeouts, And A Deadline

- Status: Accepted
- Date: 2026-12-09

## Context

One ask runs Spring AI's tool-calling loop on a servlet thread. A model that keeps asking for tools, or a provider that does not answer, could hold that thread and keep spending tokens for minutes. The rate limit in [ADR 2](0002-in-memory-ask-rate-limit-per-user.md) counts asks, not the work inside one ask.

## Decision

| Limit | Setting | Result |
|-------|---------|--------|
| 3 calls per tool, 6 in total | `spring.ai.tools.limits.*` | HTTP 502 `The model asked for too many tool calls: ...` |
| 30 seconds per model HTTP call, one retry | `spring.ai.openai.timeout`, `max-retries`, and the same for Anthropic | HTTP 502 `The model call failed: ...` |
| 60 seconds for the whole ask | `stocks.ask-deadline` | HTTP 504 |

Spring AI 2.1 does not throw when a tool limit is reached. It returns a response whose finish reason is `toolCallLimitExceeded` and whose text is the limit message. `StockAgent` checks that finish reason and returns HTTP 502 instead of passing the message on as the answer.

The deadline is checked by `AskDeadlineAdvisor` before each model round. It is created for one ask with that ask's deadline, so no shared state is involved.

## Consequences

- A normal question, one or two searches, a quote, and a history, stays well under every limit.
- The deadline does not interrupt a model call or an MCP call that is already running. The longest ask is the deadline plus one model call with its retry and one MCP call (20 seconds).
- All limits are properties and can be changed at startup with no code change.

## Alternatives Considered

- `on-limit-exceeded=return-error-response`: the model sees the error and may try again, which spends more tokens to reach the same failure.
- A hard timeout around the whole `ChatClient` call on another thread: it would interrupt a call midway, but it adds thread management to the request flow and still cannot cancel a provider request already sent.
