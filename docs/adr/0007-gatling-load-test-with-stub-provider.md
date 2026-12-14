# 7. Gatling Load Test With A Stub Provider

- Status: Accepted
- Date: 2026-12-14

## Context

The MCP server is a single process in front of TradingView and Yahoo. A load test has to show two different things: how the server behaves when thousands of clients ask at once, and that those clients do not turn into thousands of provider calls. Pointing a high-load run at the live providers could get this machine's address blocked. The test also has to speak MCP Streamable HTTP, because that is the only way into the server.

## Decision

- The load test is Gatling's Java DSL in `spring-boot-ai-stock-mcp-server-load-test`, a module next to the server and the agent. `gatling:test` runs it. `./mvnw verify` compiles the module and does not run the simulations. JaCoCo is not applied to it.
- Gatling 3.14.6 is pinned (`io.gatling.highcharts:gatling-charts-highcharts`), the 3.x line that runs on Java 25. Maven's compiler builds the simulations. Gatling's own compiler does not accept Java 25 source.
- A high-load run uses a stub provider written with the JDK `HttpServer`. It answers from the recorded TradingView and Yahoo JSON the server tests already keep, after a short delay so concurrent callers overlap. The server is pointed at it with `stocks.trading-view-url` and `stocks.yahoo-url`.
- A live run is a separate, smaller scenario. It uses the real providers, and its user count is capped. The scenario that misses the cache for every key refuses to run live.
- Before and after a run, the simulation reads `http.client.requests` from the server and prints how many requests left for a provider.

## Consequences

- No extra tool has to be installed. `./mvnw gatling:test` is enough, and the HTML report is under the module's `target/gatling`.
- `./mvnw verify` and CI gain a compile of this module and no load-test run.
- The stub and the server are two processes on one machine. The test does not measure a network hop to another host.
- A live run still sends a few real requests. The cap and the cache keep that small, and a restart of the server clears the cache before the next run.

## Alternatives Considered

- JMeter, or k6: a separate install, and a test plan outside the Java build.
- A hand-written Java runner: no HTML report, and the percentiles and error counts would be ours to maintain.
- High load against the live providers: the cache would still collapse identical keys to one call, but a scenario with many keys would flood TradingView and Yahoo.
- A stub shipped as a second Spring Boot app: another module and another port to manage, for responses the recorded JSON already has.
