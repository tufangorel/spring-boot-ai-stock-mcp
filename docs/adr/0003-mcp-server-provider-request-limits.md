# 3. MCP Server Limits Provider Requests Per Caller, Per Process, And In Flight

- Status: Accepted
- Date: 2026-12-08

## Context

The agent's ask limit ([ADR 2](0002-in-memory-ask-rate-limit-per-user.md)) does not cover a client such as Cursor or Claude Code that calls `/mcp` directly. A flood of tool calls from such a client could get this machine's address blocked by TradingView or Yahoo, and that would break every caller.

## Decision

The MCP server counts only requests that are about to leave the server for TradingView or Yahoo. A cache hit, a rejected question, and a bad ticker cost nothing. Three limits apply, in this order:

| Setting | Default | Meaning |
|---------|---------|---------|
| `stocks.provider-permits-in-flight` | `4` | Provider requests that may run at the same time, a `Semaphore` taken without waiting |
| `stocks.provider-permits-per-minute` | `30` | Provider requests one `X-User-Id` may cause in a minute |
| `stocks.provider-permits-per-minute-total` | `60` | Provider requests all callers together may cause in a minute |

The caller is the `X-User-Id` header on the MCP POST, read by `McpCaller` into the MCP transport context; a missing header uses `anonymous`. The agent forwards the ask's `X-User-Id`, so an ask spends that user's provider budget. A refusal is a tool error with a sentence the model can repeat, not HTTP 429. Permits already taken are given back when a later limit refuses.

## Consequences

- A caller that rotates its header is still stopped by the process-wide minute.
- The limits are in memory, like the ask limit, and a restart starts every minute again.
- The limits live in `ProviderBudget`, so the tools and `QuoteService` do not hold any locking.

## Alternatives Considered

- HTTP 429 from a servlet filter: an MCP client would see a transport failure instead of a sentence it can show the user, and a filter cannot tell a cache hit from a provider request.
