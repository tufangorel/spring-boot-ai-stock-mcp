# 9. Reject Tickers That Borsa Istanbul Does Not List

- Status: Accepted
- Date: 2026-12-16

## Context

A ticker that has the shape of a Borsa Istanbul symbol, such as `AAPL`, passes `Symbols.normalize` and is then sent to TradingView and Yahoo. Yahoo asks for `AAPL.IS`, which does not exist. `getQuote` can spend a TradingView request and a Yahoo fallback, and `getHistory` spends one Yahoo request. [ADR 6](0006-bounded-shared-load-cache.md) does not keep that miss, so every repeat spends the same requests and the same provider permits again. The answer the caller sees is already `notFound`, or the sentence `No Borsa Istanbul stock has the ticker X. Use findSymbol to look it up by company name.`

## Decision

- The MCP server loads the Borsa Istanbul ticker names from TradingView at startup and again every `stocks.listing-refresh` (6 hours). The page asks only for the `name` column, up to `stocks.listing-max-tickers` (5000). The refresh is the server's own request: it uses the provider retry and does not spend a caller's permit. Health may report up before the first list arrives. Until a complete list is installed, a request is answered as it was before.
- The snapshot is replaced only when the response contains every name it reported. A failed refresh, an empty page, or a page whose reported total is larger than the rows returned keeps the previous snapshot. With no snapshot, no ticker is treated as unlisted.
- After normalization, `getQuote` and `getHistory` answer an unlisted ticker before the shared cache. `getQuote` puts it in `notFound`, in request order. `getHistory` throws the existing sentence. If every ticker in a `getQuote` is answered this way, no provider is called and no permit is spent. `findSymbol` is not gated. The tool messages and the result shapes stay the same.
- A Yahoo quote or history that returns empty, an HTTP 404 or a body with no result, is remembered for `stocks.not-found-ttl` (10 minutes) in a Caffeine cache capped by `stocks.cache-max-entries` and ticked by the application clock. The next call for that ticker is answered the same way, with no provider call. A timeout, any other provider failure, and a refused permit are not remembered. This replaces the part of ADR 6 that said a ticker no provider knows is not kept. The rest of ADR 6 is unchanged.

## Consequences

- A repeated `AAPL` quote or history does not call TradingView or Yahoo and does not spend a permit, once a complete listing is loaded or once Yahoo has reported that ticker unknown.
- A TradingView outage, or a listing page that was cut off, does not start rejecting tickers that are listed. Requests fall through to the providers.
- The listing can be up to 6 hours behind a new listing on the exchange. A ticker added in that window is answered by the providers, and a real Yahoo miss is then remembered for 10 minutes.
- The not-found memory and the listing are in memory. A restart clears both, and the next listing load fills the listing again.

## Alternatives Considered

- **Ship the ticker list in the jar.** It would need no TradingView call at startup, and it would be present before the first request. It would also be wrong as soon as Borsa Istanbul listed or delisted a name, until the next release. A list refreshed from TradingView stays current without a release.
- **Fail closed when no list is loaded.** Every ticker would be rejected during a TradingView outage, including `ASELS`. Failing open keeps today's provider calls until a complete list exists.
- **Remember every failure.** A timeout or a refused permit would then be answered as "no such stock" for 10 minutes. Those are not a not-found. Only an empty Yahoo result is remembered.
