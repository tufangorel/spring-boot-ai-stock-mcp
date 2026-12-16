# 6. MCP Server Cache Is Bounded And Shares One Load Per Key

- Status: Accepted; its rule that a not-found ticker is not kept is superseded by ADR 9
- Date: 2026-12-11

## Context

The MCP server cached quotes, symbol searches, and histories for 60 seconds in `TtlCache`, a `ConcurrentHashMap` that hid an expired entry but never removed it and had no size limit. Every distinct accepted search stayed in memory for the life of the process. Two callers that missed the cache for the same key at the same moment each called the provider, and each spent a provider permit ([ADR 3](0003-mcp-server-provider-request-limits.md)).

## Decision

- `SharedLoadCache` wraps a Caffeine `AsyncCache` with `expireAfterWrite(stocks.cache-ttl)` and `maximumSize(stocks.cache-max-entries)`. One setting, `stocks.cache-max-entries=1000`, caps each of the three caches. The application `Clock` drives the expiry.
- On a miss, the first caller puts an incomplete future for the key and runs the provider load on its own request thread. A caller that asks for the same key meanwhile waits for that future, calls no provider, and spends no permit. `getQuote` loads the tickers this caller won in one batch and waits for the others.
- A load that fails, or that finds nothing, completes the future exceptionally or with null, so Caffeine removes it and the next call tries again. Every caller of that load gets the same exception, so the tool error sentence is the same for all of them.
- Caffeine logs every failed load as a WARNING with a stack trace. The tool error already reports it, so `LocalAsyncCache` logs only at `error`.

## Consequences

- The caches hold at most 1000 entries each, and expired entries are removed, so memory no longer grows with distinct searches.
- Evicting an entry only costs one later provider call. That is unlike the rate-limit buckets, where eviction would reset a caller.
- The loader keeps the caller's `X-User-Id`, its permits, and the tool span as the parent of the provider spans, because it runs on the caller's thread.
- A caller that joins a load waits as long as that load takes, up to the provider timeouts and the one retry.
- The cache is in memory. A restart empties it, and a second server process has its own.

## Alternatives Considered

- Caffeine `LoadingCache` or `AsyncCache.get` with a loader on Caffeine's pool: the load would run on another thread, which loses the caller's transport context and the parent span, and adds a thread pool.
- Caching a failure or an empty result for a short time: it would hide a provider that recovers within the minute, and an unknown ticker would stay unknown after it is listed.
- A size setting for each cache: no cache needs a different limit today.
