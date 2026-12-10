# 2. In-Memory Ask Rate Limit Per X-User-Id

- Status: Accepted
- Date: 2026-11-25, amended 2026-12-04

## Context

Each `POST /api/stocks/ask` can make several paid model calls. One caller sending questions in a loop could spend without bound. The agent runs as a single process, and there is no shared store such as Redis or a database.

## Decision

- Every ask must send `X-User-Id`. A missing or blank header is HTTP 400.
- Each `X-User-Id` gets a local Bucket4j bucket (`bucket4j_jdk17-core` 8.23.0) of `stocks.ask-permits-per-minute`, 10 by default, with an interval refill: all 10 come back when the full minute has elapsed. The 11th ask in a minute is HTTP 429 and does not call the model.
- The buckets live in a Caffeine cache with `expireAfterAccess` of one minute, so an idle user is dropped (amended 2026-12-04; the first version used a `ConcurrentHashMap` that grew for the life of the process).
- The check is a servlet filter, `AskUserRateLimitFilter`, that runs after `AskTraceFilter`, so a refused ask still returns `X-Trace-Id`.

## Consequences

- The check is a local cache lookup, with no extra process and no network call.
- The limit is not durable. A restart gives every user a full 10 again, and a second agent process has its own buckets. This is not an ACID store.
- `X-User-Id` is chosen by the caller, so a caller can get more budget by changing it. The limit protects against an accidental loop, not a deliberate attacker.
- Moving the buckets to Redis, JDBC, or Hazelcast through Bucket4j would make the limit shared and durable and would keep the header, the HTTP 400, and the HTTP 429 unchanged.

## Alternatives Considered

- A Bucket4j Spring Boot starter: it registers its own filter and its own rejection response, and this agent sets its own HTTP 400 and HTTP 429 reasons.
- A greedy refill: about one token every six seconds, so the 11th ask could pass before the minute in `Try again in a minute.` ended.
