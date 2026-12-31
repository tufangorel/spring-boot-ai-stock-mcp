# 12. Fixed Argument Fuzz Corpus Inside Verify

- Status: Accepted
- Date: 2026-12-31

## Context

The MCP tool tests call `getQuote`, `getHistory`, and `findSymbol` with valid arguments. An MCP client can still send an empty list, a wrong JSON type, an unknown field, or an unknown tool name through `/mcp` without a model. Those inputs have to stay a client error and must not call a provider.

## Decision

`./mvnw verify` runs one parameterized corpus in `ToolArgumentFuzzTests`. The rows are fixed: empty, null, string, oversized, and extra-field `getQuote` arguments; `getHistory` with the end before the start and with no symbol; `findSymbol` with an empty query; an unknown tool name; and `arguments` as a JSON array. Each row posts raw Streamable HTTP on a live session. A pass is an `/mcp` status other than 500, a tool error or a JSON-RPC error, and no provider mock call. A valid ASELS `getQuote` in the same class still calls the mock once.

## Consequences

- Verify covers the bad-argument shapes a client can send, with no API key and no live provider.
- The corpus does not grow or change between runs, so a failure is a server change.
- A new bad shape is a new row in that same corpus.

## Alternatives Considered

- **A property-based library.** Random cases would make the build flaky: one run could pass and the next could fail on a newly generated input.
- **Manual calls against a running jar.** Verify would not repeat the check.
