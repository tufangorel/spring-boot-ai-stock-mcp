package org.example.stock.mcp;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.example.stock.mcp.StockData.Quote;
import org.example.stock.mcp.provider.TradingViewClient;
import org.example.stock.mcp.provider.YahooClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * A fixed corpus of bad {@code tools/call} arguments on a live MCP session. Valid-argument tests do not send an empty
 * list, a wrong JSON type, or an unknown tool name through {@code /mcp}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "spring.ai.mcp.client.enabled=false", "stocks.listing-refresh-enabled=false" })
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class ToolArgumentFuzzTests {

	private static final String ACCEPT = "application/json, text/event-stream";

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

	private String session;

	@BeforeEach
	void openSession() throws Exception {
		HttpResponse<String> initialize = post("""
				{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"argument-fuzz","version":"1"}}}""",
				null);
		assertThat(initialize.statusCode()).isEqualTo(200);
		session = initialize.headers().firstValue("Mcp-Session-Id").orElseThrow();
		HttpResponse<String> initialized = post("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}", session);
		assertThat(initialized.statusCode()).isEqualTo(202);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("badCalls")
	void rejectsBadArgumentsWithoutCallingAProvider(String name, String body) throws Exception {
		HttpResponse<String> response = post(body, session);

		assertThat(response.statusCode()).as(name).isNotEqualTo(500);
		JsonNode message = JSON.readTree(jsonBody(response.body()));
		assertThat(isClientError(message)).as(name + " body " + response.body()).isTrue();
		verify(tradingView, never()).quotes(any(), anyBoolean());
		verify(tradingView, never()).search(anyString(), anyInt());
		verify(yahoo, never()).quote(anyString(), anyBoolean());
		verify(yahoo, never()).history(anyString(), anyString(), anyString(), anyInt());
	}

	@Test
	void validAselsQuoteStillCallsTheMockOnce() throws Exception {
		given(tradingView.quotes(eq(List.of("ASELS")), anyBoolean())).willReturn(List.of(ASELS));

		HttpResponse<String> response = post(
				"{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\",\"params\":{\"name\":\"getQuote\",\"arguments\":{\"symbols\":[\"ASELS\"]}}}",
				session);

		assertThat(response.statusCode()).isEqualTo(200);
		JsonNode result = JSON.readTree(jsonBody(response.body())).path("result");
		assertThat(result.path("isError").asBoolean()).isFalse();
		assertThat(result.path("content").path(0).path("text").asText()).contains("\"symbol\":\"ASELS\"");
		verify(tradingView).quotes(eq(List.of("ASELS")), anyBoolean());
	}

	static Stream<Arguments> badCalls() {
		String longSymbol = "A".repeat(10_000);
		String thousand = IntStream.range(0, 1_000)
				.mapToObj(i -> "\"S" + i + "\"")
				.collect(Collectors.joining(",", "[", "]"));
		return Stream.of(
				Arguments.of("getQuote empty symbols", call("getQuote", "{\"symbols\":[]}")),
				Arguments.of("getQuote null symbols", call("getQuote", "{\"symbols\":null}")),
				Arguments.of("getQuote symbols as a string", call("getQuote", "{\"symbols\":\"ASELS\"}")),
				Arguments.of("getQuote one 10000-character symbol",
						call("getQuote", "{\"symbols\":[\"" + longSymbol + "\"]}")),
				Arguments.of("getQuote 1000 symbols", call("getQuote", "{\"symbols\":" + thousand + "}")),
				Arguments.of("getQuote unknown extra field",
						call("getQuote", "{\"symbols\":[\"ASELS\"],\"extra\":true}")),
				Arguments.of("getHistory end before start",
						call("getHistory",
								"{\"symbol\":\"ASELS\",\"range\":\"1d\",\"start\":\"2026-12-31\",\"end\":\"2026-01-01\"}")),
				Arguments.of("getHistory no symbol", call("getHistory", "{\"range\":\"1d\"}")),
				Arguments.of("findSymbol empty query", call("findSymbol", "{\"query\":\"\"}")),
				Arguments.of("unknown tool name",
						"{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\",\"params\":{\"name\":\"noSuchTool\",\"arguments\":{}}}"),
				Arguments.of("arguments as a JSON array",
						"{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\",\"params\":{\"name\":\"getQuote\",\"arguments\":[]}}"));
	}

	private static String call(String tool, String arguments) {
		return "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\",\"params\":{\"name\":\"" + tool
				+ "\",\"arguments\":" + arguments + "}}";
	}

	private HttpResponse<String> post(String body, String sessionId) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/mcp"))
				.timeout(Duration.ofSeconds(10))
				.header("Content-Type", "application/json")
				.header("Accept", ACCEPT)
				.header("X-User-Id", "fuzz")
				.POST(HttpRequest.BodyPublishers.ofString(body));
		if (sessionId != null) {
			request.header("Mcp-Session-Id", sessionId);
		}
		return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
	}

	private static boolean isClientError(JsonNode message) {
		if (message.has("error")) {
			return true;
		}
		return message.path("result").path("isError").asBoolean();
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
