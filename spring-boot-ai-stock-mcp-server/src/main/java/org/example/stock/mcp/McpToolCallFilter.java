package org.example.stock.mcp;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Rejects a {@code tools/call} whose {@code arguments} are not an object, or that names a field the tool does not
 * declare. The SDK otherwise ignores an extra field and answers an array with an empty HTTP 200.
 */
@Component
class McpToolCallFilter extends OncePerRequestFilter {

	private static final Map<String, Set<String>> ALLOWED = Map.of(
			"findSymbol", Set.of("query"),
			"getQuote", Set.of("symbols"),
			"getHistory", Set.of("symbol", "range", "interval"));

	private final JsonMapper json;

	McpToolCallFilter(JsonMapper json) {
		this.json = json;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return !"POST".equals(request.getMethod()) || !"/mcp".equals(request.getRequestURI());
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		byte[] body = request.getInputStream().readAllBytes();
		JsonNode message = read(body);
		if (message != null && "tools/call".equals(message.path("method").asText())) {
			JsonNode arguments = message.path("params").path("arguments");
			if (!arguments.isMissingNode() && !arguments.isNull() && !arguments.isObject()) {
				write(response, jsonRpcError(message, "Tool arguments must be a JSON object."));
				return;
			}
			String extra = extraField(message.path("params").path("name").asText(), arguments);
			if (extra != null) {
				write(response, toolError(message, "Unknown argument \"" + extra + "\"."));
				return;
			}
		}
		chain.doFilter(new RepeatableRequest(request, body), response);
	}

	private JsonNode read(byte[] body) {
		if (body.length == 0) {
			return null;
		}
		try {
			return json.readTree(body);
		}
		catch (RuntimeException ex) {
			return null;
		}
	}

	private static String extraField(String tool, JsonNode arguments) {
		Set<String> allowed = ALLOWED.get(tool);
		if (allowed == null || !arguments.isObject()) {
			return null;
		}
		for (Entry<String, JsonNode> field : arguments.properties()) {
			if (!allowed.contains(field.getKey())) {
				return field.getKey();
			}
		}
		return null;
	}

	private ObjectNode jsonRpcError(JsonNode message, String text) {
		ObjectNode error = json.createObjectNode();
		error.put("jsonrpc", "2.0");
		error.set("id", message.get("id"));
		ObjectNode detail = error.putObject("error");
		detail.put("code", -32602);
		detail.put("message", text);
		return error;
	}

	private ObjectNode toolError(JsonNode message, String text) {
		ObjectNode result = json.createObjectNode();
		result.put("jsonrpc", "2.0");
		result.set("id", message.get("id"));
		ObjectNode payload = result.putObject("result");
		payload.put("isError", true);
		ObjectNode content = payload.putArray("content").addObject();
		content.put("type", "text");
		content.put("text", text);
		return result;
	}

	private void write(HttpServletResponse response, ObjectNode body) throws IOException {
		response.setStatus(HttpServletResponse.SC_OK);
		response.setContentType("application/json");
		response.getOutputStream().write(json.writeValueAsBytes(body));
	}

	/** Lets the MCP transport read the body after this filter has already parsed it. */
	private static final class RepeatableRequest extends HttpServletRequestWrapper {

		private final byte[] body;

		private RepeatableRequest(HttpServletRequest request, byte[] body) {
			super(request);
			this.body = body;
		}

		@Override
		public ServletInputStream getInputStream() {
			ByteArrayInputStream input = new ByteArrayInputStream(body);
			return new ServletInputStream() {
				@Override
				public int read() {
					return input.read();
				}

				@Override
				public boolean isFinished() {
					return input.available() == 0;
				}

				@Override
				public boolean isReady() {
					return true;
				}

				@Override
				public void setReadListener(ReadListener listener) {
				}
			};
		}

		@Override
		public BufferedReader getReader() {
			return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
		}

	}

}
