package org.example.stock.mcp;

import java.nio.charset.StandardCharsets;

import jakarta.servlet.ServletInputStream;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** The {@code /mcp} filter that rejects a non-object {@code arguments} value and an undeclared tool field. */
class McpToolCallFilterTests {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final McpToolCallFilter filter = new McpToolCallFilter(JSON);

	@Test
	void leavesAGetAlone() throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/mcp");
		MockFilterChain chain = new MockFilterChain();

		filter.doFilter(request, new MockHttpServletResponse(), chain);

		assertThat(chain.getRequest()).isSameAs(request);
	}

	@Test
	void leavesAnotherPathAlone() throws Exception {
		MockHttpServletRequest request = post("/actuator/health", "{}");
		MockFilterChain chain = new MockFilterChain();

		filter.doFilter(request, new MockHttpServletResponse(), chain);

		assertThat(chain.getRequest()).isSameAs(request);
	}

	@Test
	void passesAnEmptyBodyThrough() throws Exception {
		assertPassedThrough("");
	}

	@Test
	void passesInvalidJsonThrough() throws Exception {
		assertPassedThrough("{");
	}

	@Test
	void passesInitializeThrough() throws Exception {
		assertPassedThrough("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{}}");
	}

	@Test
	void passesMissingArgumentsThrough() throws Exception {
		assertPassedThrough(call("getQuote", null));
	}

	@Test
	void passesNullArgumentsThrough() throws Exception {
		MockHttpServletRequest request = post("/mcp",
				"{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\",\"params\":{\"name\":\"getQuote\",\"arguments\":null}}");
		MockFilterChain chain = new MockFilterChain();

		filter.doFilter(request, new MockHttpServletResponse(), chain);

		assertThat(chain.getRequest()).isNotNull();
	}

	@Test
	void passesDeclaredFieldsThroughAndReplaysTheBody() throws Exception {
		String body = call("getQuote", "{\"symbols\":[\"ASELS\"]}");
		MockHttpServletRequest request = post("/mcp", body);
		MockFilterChain chain = new MockFilterChain();

		filter.doFilter(request, new MockHttpServletResponse(), chain);

		assertThat(chain.getRequest()).isNotSameAs(request);
		assertThat(chain.getRequest().getReader().readLine()).isEqualTo(body);
		ServletInputStream input = chain.getRequest().getInputStream();
		assertThat(input.isReady()).isTrue();
		assertThat(input.isFinished()).isFalse();
		input.setReadListener(null);
		assertThat(new String(input.readAllBytes(), StandardCharsets.UTF_8)).isEqualTo(body);
		assertThat(input.isFinished()).isTrue();
		assertThat(input.read()).isEqualTo(-1);
	}

	@Test
	void passesAnUnknownToolThrough() throws Exception {
		assertPassedThrough(call("noSuchTool", "{\"extra\":true}"));
	}

	@Test
	void rejectsArrayArguments() throws Exception {
		MockHttpServletResponse response = reject(call("getQuote", "[]"));

		JsonNode message = JSON.readTree(response.getContentAsByteArray());
		assertThat(response.getStatus()).isEqualTo(200);
		assertThat(message.path("error").path("code").asInt()).isEqualTo(-32602);
		assertThat(message.path("error").path("message").asText()).isEqualTo("Tool arguments must be a JSON object.");
	}

	@Test
	void rejectsAnUnknownQuoteField() throws Exception {
		assertUnknownField(call("getQuote", "{\"symbols\":[\"ASELS\"],\"extra\":true}"), "extra");
	}

	@Test
	void rejectsHistoryStartAndEnd() throws Exception {
		assertUnknownField(
				call("getHistory",
						"{\"symbol\":\"ASELS\",\"range\":\"1d\",\"start\":\"2026-12-31\",\"end\":\"2026-01-01\"}"),
				"start");
	}

	@Test
	void rejectsAnUnknownFindSymbolField() throws Exception {
		assertUnknownField(call("findSymbol", "{\"query\":\"aselsan\",\"limit\":1}"), "limit");
	}

	private void assertPassedThrough(String body) throws Exception {
		MockFilterChain chain = new MockFilterChain();
		filter.doFilter(post("/mcp", body), new MockHttpServletResponse(), chain);
		assertThat(chain.getRequest()).isNotNull();
	}

	private void assertUnknownField(String body, String field) throws Exception {
		JsonNode message = JSON.readTree(reject(body).getContentAsByteArray());
		assertThat(message.path("result").path("isError").asBoolean()).isTrue();
		assertThat(message.path("result").path("content").path(0).path("text").asText())
				.isEqualTo("Unknown argument \"" + field + "\".");
	}

	private MockHttpServletResponse reject(String body) throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		MockFilterChain chain = new MockFilterChain();
		filter.doFilter(post("/mcp", body), response, chain);
		assertThat(chain.getRequest()).isNull();
		return response;
	}

	private static MockHttpServletRequest post(String path, String body) {
		MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
		request.setContent(body.getBytes(StandardCharsets.UTF_8));
		return request;
	}

	private static String call(String tool, String arguments) {
		if (arguments == null) {
			return "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\",\"params\":{\"name\":\"" + tool + "\"}}";
		}
		return "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\",\"params\":{\"name\":\"" + tool
				+ "\",\"arguments\":" + arguments + "}}";
	}

}
