# 8. Graceful Shutdown For An In-Flight Ask

- Status: Accepted
- Date: 2026-12-15

## Context

One ask runs on a servlet thread and can be inside a model HTTP call when the process is asked to stop. [ADR 4](0004-bound-each-ask.md) does not interrupt a model round or an MCP call that has already started. The longest such ask is the 60-second deadline, plus one model call with its retry, plus one MCP call. Spring Boot's default shutdown is immediate, and its default grace period is 30 seconds. Either one drops the client during that round instead of returning 200, 502, or 504.

## Decision

The agent sets `server.shutdown=graceful` and `spring.lifecycle.timeout-per-shutdown-phase=140s`. The 140 seconds are `stocks.ask-deadline` (60s) plus `spring.ai.openai.timeout` times `max-retries + 1` (30s + 30s) plus `spring.ai.mcp.client.request-timeout` (20s). Anthropic uses the same model timeout and one retry. There is no new type, and `ChatClient` is not wrapped in a thread that cancels the model call. The Actuator shutdown endpoint stays off.

## Consequences

- A stop waits up to 140 seconds for an ask that has already entered a model round. New connections are not accepted during that wait.
- The MCP client closes and traces flush after the wait, when the context stops. A round that is already running still is not interrupted.
- Changing the deadline, the model timeout, the retry count, or the MCP timeout means changing this 140 seconds as well. The settings test fails until they match.

## Alternatives Considered

- The 30-second default grace period: shorter than one model call that has already started, so the client is dropped mid-round.
- Interrupting the model call: a provider request already sent cannot be cancelled, and [ADR 4](0004-bound-each-ask.md) already rejected a second thread around the whole ask.
- Exposing the Actuator shutdown endpoint: the agent has no authentication, so that endpoint would let any caller stop it.
