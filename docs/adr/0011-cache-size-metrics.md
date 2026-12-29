# 11. Cache And Caller-Budget Sizes On The Metrics Endpoint

- Status: Accepted
- Date: 2026-12-29

## Context

The quote cache, the not-found memory, and the caller-budget map are Caffeine caches with size caps ([ADR 6](0006-bounded-shared-load-cache.md), [ADR 3](0003-mcp-server-provider-request-limits.md), [ADR 9](0009-reject-unlisted-bist-tickers.md)). A one-minute capacity run does not show whether those maps grow over time. The server already exposes `/actuator/metrics`, including `jvm.memory.used`. Heap alone cannot tell a growing cache from ordinary JVM warmup.

## Decision

The server publishes three gauges on that same metrics endpoint: `stocks.cache.quotes`, `stocks.cache.notfound`, and `stocks.budget.callers`. Each gauge is the estimated size of one of those Caffeine caches after expired entries are removed. The quote-cache cap stays `stocks.cache-max-entries` (1000). The not-found memory keeps the same cap. The caller-budget map still drops a caller that has not called for one minute. No new endpoint is added.

## Consequences

- A soak can read the three sizes next to used heap, without a new port or a new Actuator exposure.
- The gauges are estimates, the same numbers the caches already compute for their own size checks.
- Search and history caches are not published. The soak asks only for one quote.

## Alternatives Considered

- **Judge the soak from heap alone.** Used heap moves with garbage collection and class loading, so a stable heap would not prove the caches stayed inside their caps, and a growing heap would not say which map grew.
- **A new diagnostic endpoint.** `/actuator/metrics` already serves gauges. A second address would repeat that.
