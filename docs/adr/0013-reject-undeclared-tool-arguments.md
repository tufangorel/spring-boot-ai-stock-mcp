# 13. Reject Undeclared Tool Arguments On `/mcp`

- Status: Accepted
- Date: 2026-12-31

## Context

Spring AI generates the tool schemas with extra properties allowed, so `getQuote` with an unknown field still ran and called a provider. `getHistory` with `start` and `end` ignored those fields and fetched the default range. `arguments` as a JSON array failed inside the SDK with an empty HTTP 200. The argument fuzz corpus requires those calls to stay a client error and not call a provider.

## Decision

`McpToolCallFilter` runs on `POST /mcp`. A `tools/call` whose `arguments` are present and are not a JSON object returns JSON-RPC error `-32602`. A known tool that names a field it does not declare returns a tool error `Unknown argument "…"`. The declared fields are `query` for `findSymbol`, `symbols` for `getQuote`, and `symbol`, `range`, and `interval` for `getHistory`. Any other method, an unknown tool name, and a body the filter cannot parse pass through to the SDK. The filter reads the body once and replays it for the transport.

## Consequences

- An extra field and a non-object `arguments` value never reach a provider.
- A valid call with only the declared fields is unchanged.
- The published tool schema still allows extra properties. The filter is what rejects them.

## Alternatives Considered

- **Set `additionalProperties: false` on the generated schema.** Spring AI's schema generation currently allows extra properties, and that setting would still leave an array `arguments` value as an empty HTTP 200.
- **Ignore extra fields.** A client that sent `start` and `end` would receive a history for the default range, which is not the range it asked for.
- **HTTP 400 from the filter.** Other tool-input failures are a tool error or a JSON-RPC error on HTTP 200. A transport failure would be a different shape for the same class of bad input.
