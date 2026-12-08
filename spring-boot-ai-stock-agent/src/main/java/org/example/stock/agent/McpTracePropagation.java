package org.example.stock.agent;

import java.net.URI;
import java.net.http.HttpRequest;
import java.util.HashMap;
import java.util.Map;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.transport.customizer.McpSyncHttpClientRequestCustomizer;
import io.modelcontextprotocol.common.McpTransportContext;
import org.springframework.ai.mcp.customizer.McpClientCustomizer;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * Puts the current span on the MCP HTTP request as a W3C {@code traceparent} header, and the {@code X-User-Id} that
 * {@link AskUserRateLimitFilter} accepted for this ask as the same header, so the MCP server keeps its provider budget
 * for that user. Both values are captured on the calling thread and read from the MCP transport context, because the
 * HTTP call itself may run on another thread. {@code X-Trace-Id} is not sent, and the user id is not part of the tool
 * arguments.
 */
@Component
class McpTracePropagation implements McpSyncHttpClientRequestCustomizer, McpClientCustomizer<McpClient.SyncSpec> {

	static final String TRACEPARENT = "traceparent";

	private final Tracer tracer;

	McpTracePropagation(Tracer tracer) {
		this.tracer = tracer;
	}

	@Override
	public void customize(String name, McpClient.SyncSpec spec) {
		spec.transportContextProvider(this::context);
	}

	@Override
	public void customize(HttpRequest.Builder builder, String method, URI endpoint, String body,
			McpTransportContext context) {
		if (!"POST".equals(method) || context == null) {
			return;
		}
		copy(builder, context, TRACEPARENT);
		copy(builder, context, AskUserLimiter.USER_HEADER);
	}

	McpTransportContext context() {
		Map<String, Object> values = new HashMap<>();
		Span span = tracer.currentSpan();
		if (AskTraceIds.present(span)) {
			values.put(TRACEPARENT, header(span));
		}
		String user = currentUser();
		if (user != null) {
			values.put(AskUserLimiter.USER_HEADER, user);
		}
		return values.isEmpty() ? McpTransportContext.EMPTY : McpTransportContext.create(values);
	}

	static String header(Span span) {
		String flags = Boolean.FALSE.equals(span.context().sampled()) ? "00" : "01";
		return "00-" + span.context().traceId() + "-" + span.context().spanId() + "-" + flags;
	}

	private static void copy(HttpRequest.Builder builder, McpTransportContext context, String name) {
		if (context.get(name) instanceof String value) {
			builder.header(name, value);
		}
	}

	private static String currentUser() {
		RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
		if (attributes == null) {
			return null;
		}
		return attributes.getAttribute(AskUserRateLimitFilter.USER_REQUEST_ATTRIBUTE,
				RequestAttributes.SCOPE_REQUEST) instanceof String user ? user : null;
	}

}
