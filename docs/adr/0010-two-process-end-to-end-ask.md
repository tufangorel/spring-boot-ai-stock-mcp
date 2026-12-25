# 10. Two-Process End-To-End Ask

- Status: Accepted
- Date: 2026-12-25

## Context

The agent tests disable the MCP client and use fake tools. The server MCP test never starts the agent. Health checks and the 20-user smoke never send `POST /api/stocks/ask` across that boundary. A verify-time check has to prove one ask travels from the agent to a real MCP server without a model API key.

## Decision

`./mvnw verify` starts the packaged MCP server as its own process on `127.0.0.1` and a free port. The provider URLs point at a JDK HTTP stub in the test JVM, and listing refresh is off. The agent stays in the test JVM with the MCP client enabled and `ScriptedChatModel` as the chat model. The script calls `findSymbol`, then `getQuote`, then answers from the tool result. The ask returns 200, the quote symbol is ASELS, and the stub saw one quote fetch. The server process is stopped after the test.

## Consequences

- One ask now crosses the agent-to-server wire during verify, with no API key and no live provider.
- The agent module depends on the server jar at test scope so verify builds that jar first. The jar stays off the test classpath, so the server's `application.properties` cannot override the agent.
- The check does not start the agent jar, Jaeger, or the load-test script. `load-test.ps1` is left alone because its `finally` block kills a host `java` process whose command line contains the server jar.

## Alternatives Considered

- **One JVM with two Spring contexts.** The agent and the server would share a process, so the check would not prove the packaged server jar or Streamable HTTP between two processes.
- **A manual script.** A person would have to start both jars. Verify would not run the check.
- **A live model.** The ask would need an API key, and a different model reply would make the assertion depend on the provider.
