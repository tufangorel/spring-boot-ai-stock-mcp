# 14. External Synthetic Probe

- Status: Accepted
- Date: 2027-01-01

## Context

`GET /actuator/health` can be `UP` while `findSymbol` and `getQuote` are broken. The health groups report the process and the last provider outcome. They do not open an MCP session or call a tool. The load-test scripts start their own server and stop the host JVM that is running the jar, so they cannot check a server that is already up.

## Decision

The probe is an external script, `probe.ps1` and `probe.sh`. It talks only to a server that is already listening, default `http://127.0.0.1:8081`. It opens a Streamable HTTP session, calls `findSymbol` with query `aselsan`, then `getQuote` with symbols `["ASELS"]`. A pass is HTTP 200, `"isError":false`, and `ASELS` in both tool bodies. The script does not start or stop the server, and `./mvnw verify` does not run it.

## Consequences

- A running jar can be checked without stopping it and without an API key.
- The documented run points the server at the local stub, so TradingView and Yahoo are not required.
- A stuck process that cannot answer `/mcp` fails the probe from the outside.

## Alternatives Considered

- **A scheduled check inside the server.** A process that is too stuck to run that check cannot report its own failure.
- **Reuse `load-test.ps1`.** That script starts its own server and kills the host JVM that is running the jar.
