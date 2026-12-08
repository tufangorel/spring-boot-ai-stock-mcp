package org.example.stock.mcp;

import java.util.Map;

import io.modelcontextprotocol.common.McpTransportContext;
import org.springframework.web.servlet.function.ServerRequest;

/**
 * The caller a provider budget is kept for: the {@code X-User-Id} header of the MCP POST, or {@code anonymous} when
 * it is missing or blank. It is a label the client chooses, not a login. The transport reads it from each HTTP
 * request into the {@link McpTransportContext} that the SDK hands to the tool.
 */
final class McpCaller {

	static final String HEADER = "X-User-Id";

	static final String ANONYMOUS = "anonymous";

	private static final String CONTEXT_KEY = "stocks.caller";

	private McpCaller() {
	}

	static McpTransportContext context(ServerRequest request) {
		return McpTransportContext.create(Map.of(CONTEXT_KEY, fromHeader(request.headers().firstHeader(HEADER))));
	}

	static String of(McpTransportContext context) {
		Object caller = context == null ? null : context.get(CONTEXT_KEY);
		return caller instanceof String text ? text : ANONYMOUS;
	}

	static String fromHeader(String header) {
		return header == null || header.isBlank() ? ANONYMOUS : header.strip();
	}

}
