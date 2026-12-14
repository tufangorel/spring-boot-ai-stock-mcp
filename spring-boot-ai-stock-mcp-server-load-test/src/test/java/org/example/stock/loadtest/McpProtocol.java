package org.example.stock.loadtest;

import io.gatling.javaapi.http.HttpProtocolBuilder;
import io.gatling.javaapi.http.HttpRequestActionBuilder;

import static io.gatling.javaapi.core.CoreDsl.StringBody;
import static io.gatling.javaapi.core.CoreDsl.bodyString;
import static io.gatling.javaapi.core.CoreDsl.exec;
import static io.gatling.javaapi.core.CoreDsl.substring;
import static io.gatling.javaapi.http.HttpDsl.header;
import static io.gatling.javaapi.http.HttpDsl.http;
import static io.gatling.javaapi.http.HttpDsl.status;

/** The MCP Streamable HTTP exchange shared by every simulation: one virtual user is one client. */
final class McpProtocol {

	private static final String ACCEPT = "application/json, text/event-stream";

	private McpProtocol() {
	}

	/**
	 * Each virtual user opens its own connection. A queued request may wait out the server's thread pool. Gatling 3.14
	 * has no request timeout on this builder; {@code gatling.conf} sets it to 120 seconds.
	 */
	static HttpProtocolBuilder protocol(String baseUrl) {
		return http.baseUrl(baseUrl)
				.acceptHeader(ACCEPT)
				.contentTypeHeader("application/json")
				.header("X-User-Id", "load-test");
	}

	/** {@code initialize}, then {@code notifications/initialized}. The session id is kept for the tool call. */
	static io.gatling.javaapi.core.ChainBuilder session() {
		return exec(http("initialize").post("/mcp")
				.header("Accept", ACCEPT)
				.body(StringBody("""
						{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"gatling","version":"1"}}}"""))
				.check(status().is(200))
				.check(header("Mcp-Session-Id").saveAs("mcpSession")))
				.exec(http("initialized").post("/mcp")
						.header("Accept", ACCEPT)
						.header("Mcp-Session-Id", "#{mcpSession}")
						.body(StringBody("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}"))
						.check(status().is(202)));
	}

	/**
	 * One {@code tools/call}. When {@code allowToolError} is set, the rate-limit sentence is a successful request:
	 * the distinct-keys run expects it. Otherwise {@code "isError":false} is required, so a tool error fails the
	 * request.
	 */
	static HttpRequestActionBuilder tool(String name, String arguments, boolean allowToolError) {
		HttpRequestActionBuilder request = http(name).post("/mcp")
				.header("Accept", ACCEPT)
				.header("Mcp-Session-Id", "#{mcpSession}")
				.body(StringBody("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\",\"params\":{\"name\":\""
						+ name + "\",\"arguments\":" + arguments + "}}"))
				.check(status().is(200));
		if (allowToolError) {
			return request.check(bodyString().transform(text -> text.contains("\"isError\":false")
					|| text.contains("Too many data requests") ? text : null));
		}
		return request.check(substring("\"isError\":false"));
	}

}
