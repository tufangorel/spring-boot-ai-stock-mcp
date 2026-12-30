package org.example.stock.mcp;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;

import org.example.stock.mcp.StockData.Quote;
import org.example.stock.mcp.provider.TradingViewClient;
import org.example.stock.mcp.provider.YahooClient;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;

/**
 * Raw Streamable HTTP initialize calls. The Spring AI MCP client and the single Gatling body do not cover a second
 * client shape, an older protocol version, or a missing Accept header.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "spring.ai.mcp.client.enabled=false", "stocks.listing-refresh-enabled=false" })
class McpClientCompatibilityTests {

	private static final String ACCEPT = "application/json, text/event-stream";

	private static final String GATLING_INITIALIZE = """
			{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"gatling","version":"1"}}}""";

	private static final String CURSOR_INITIALIZE = """
			{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{"tools":{}},"clientInfo":{"name":"cursor","version":"1"}}}""";

	private static final String OLD_INITIALIZE = """
			{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2024-11-05","capabilities":{},"clientInfo":{"name":"gatling","version":"1"}}}""";

	private static final Quote ASELS = new Quote("ASELS", "Aselsan Elektronik Sanayi ve Ticaret A.S. Class B", 330.75,
			"TRY", 1.75, 0.53, 329.5, 335.75, 325.25, 30437685L, OffsetDateTime.parse("2026-11-06T15:40:11+03:00"), 15,
			"TradingView", true);

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

	@LocalServerPort
	private int port;

	@MockitoBean
	private TradingViewClient tradingView;

	@MockitoBean
	private YahooClient yahoo;

	@Test
	void acceptsTheGatlingInitializeBody() throws Exception {
		HttpResponse<String> response = post(GATLING_INITIALIZE, ACCEPT, null);

		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(sessionId(response)).isNotBlank();
	}

	@Test
	void acceptsACursorShapedClientAndAnswersGetQuote() throws Exception {
		given(tradingView.quotes(eq(List.of("ASELS")), anyBoolean())).willReturn(List.of(ASELS));

		HttpResponse<String> initialize = post(CURSOR_INITIALIZE, ACCEPT, null);
		assertThat(initialize.statusCode()).isEqualTo(200);
		String session = sessionId(initialize);
		assertThat(session).isNotBlank();

		HttpResponse<String> initialized = post("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}", ACCEPT,
				session);
		assertThat(initialized.statusCode()).isEqualTo(202);

		HttpResponse<String> quote = post(
				"{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\",\"params\":{\"name\":\"getQuote\",\"arguments\":{\"symbols\":[\"ASELS\"]}}}",
				ACCEPT, session);
		assertThat(quote.statusCode()).isEqualTo(200);
		JsonNode result = JSON.readTree(jsonBody(quote.body())).path("result");
		assertThat(result.path("isError").asBoolean()).isFalse();
		assertThat(result.path("content").path(0).path("text").asText()).contains("\"symbol\":\"ASELS\"");
	}

	@Test
	void acceptsTheOldProtocolVersionAndEchoesIt() throws Exception {
		HttpResponse<String> response = post(OLD_INITIALIZE, ACCEPT, null);

		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(sessionId(response)).isNotBlank();
		JsonNode result = JSON.readTree(jsonBody(response.body())).path("result");
		assertThat(result.path("protocolVersion").asText()).isEqualTo("2024-11-05");
		assertThat(result.path("serverInfo").path("name").asText()).isEqualTo("spring-boot-ai-stock-mcp-server");
	}

	@Test
	void rejectsInitializeWithoutAcceptAsAClientError() throws Exception {
		HttpResponse<String> response = post(GATLING_INITIALIZE, null, null);

		assertThat(response.statusCode()).isEqualTo(400);
		assertThat(response.body()).contains("Invalid Accept headers. Expected TEXT_EVENT_STREAM and APPLICATION_JSON");
	}

	private HttpResponse<String> post(String body, String accept, String session) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/mcp"))
				.timeout(Duration.ofSeconds(10))
				.header("Content-Type", "application/json")
				.header("X-User-Id", "compat")
				.POST(HttpRequest.BodyPublishers.ofString(body));
		if (accept != null) {
			request.header("Accept", accept);
		}
		if (session != null) {
			request.header("Mcp-Session-Id", session);
		}
		return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
	}

	private static String sessionId(HttpResponse<String> response) {
		return response.headers().firstValue("Mcp-Session-Id").orElse("");
	}

	private static String jsonBody(String body) {
		for (String line : body.split("\\R")) {
			if (line.startsWith("data:")) {
				return line.substring("data:".length()).trim();
			}
		}
		return body.trim();
	}

}
