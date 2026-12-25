package org.example.stock.agent;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The agent in this JVM asks the real MCP server process. A JDK stub answers TradingView, so the check needs no
 * API key and no live provider.
 */
@SpringBootTest(properties = "spring.ai.openai.api-key=test-key")
@AutoConfigureMockMvc
@Import(TwoProcessE2eConfiguration.class)
class TwoProcessEndToEndTests {

	private static final String SEARCH_JSON = """
			{"totalCount":1,"data":[{"s":"BIST:ASELS","d":["ASELS","Aselsan Elektronik Sanayi ve Ticaret A.S. Class B","BIST"]}]}""";

	private static final String QUOTE_JSON = """
			{"totalCount":1,"data":[{"s":"BIST:ASELS","d":["ASELS","Aselsan Elektronik Sanayi ve Ticaret A.S. Class B",330.75,1.75,0.5319148936170213,329.5,335.75,325.25,30437685,"TRY",1793968811,"delayed_streaming_900"]}]}""";

	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

	private static HttpServer stub;

	private static ExecutorService stubThreads;

	private static Process server;

	private static int serverPort;

	private static final AtomicInteger quoteFetches = new AtomicInteger();

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private ScriptedChatModel model;

	@DynamicPropertySource
	static void startServer(DynamicPropertyRegistry registry) throws Exception {
		startStub();
		serverPort = freePort();
		Path jar = serverJar();
		Path log = Path.of("target", "two-process-e2e-server.log");
		Files.createDirectories(log.getParent());
		server = new ProcessBuilder(javaBinary(), "-jar", jar.toString(), "--server.port=" + serverPort,
				"--server.address=127.0.0.1", "--stocks.listing-refresh-enabled=false",
				"--stocks.trading-view-url=http://127.0.0.1:" + stub.getAddress().getPort(),
				"--stocks.yahoo-url=http://127.0.0.1:" + stub.getAddress().getPort())
				.redirectOutput(log.toFile())
				.redirectError(log.toFile())
				.start();
		awaitHealth(log);
		registry.add("spring.ai.mcp.client.streamable-http.connections.stocks.url",
				() -> "http://127.0.0.1:" + serverPort);
	}

	@AfterAll
	static void stopServer() throws InterruptedException {
		if (server != null) {
			server.destroy();
			if (!server.waitFor(10, TimeUnit.SECONDS)) {
				server.destroyForcibly();
				server.waitFor(5, TimeUnit.SECONDS);
			}
		}
		if (stub != null) {
			stub.stop(0);
		}
		if (stubThreads != null) {
			stubThreads.shutdownNow();
		}
	}

	@Test
	void asksTheServerProcessForAnAselsQuote() throws Exception {
		model.script(model.callTool("findSymbol", "{\"query\":\"Aselsan\"}"),
				model.callTool("getQuote", "{\"symbols\":[\"ASELS\"]}"), ScriptedChatModel.answer(Samples.ANSWER));

		mockMvc.perform(post("/api/stocks/ask").header(AskUserLimiter.USER_HEADER, "e2e-reader")
						.contentType(MediaType.APPLICATION_JSON)
						.content(StockAgentIntegrationTests.README_REQUEST))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.quotes[0].symbol").value("ASELS"));

		assertThat(quoteFetches.get()).isEqualTo(1);
	}

	private static void startStub() throws IOException {
		stubThreads = Executors.newVirtualThreadPerTaskExecutor();
		stub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		stub.createContext("/turkey/scan", TwoProcessEndToEndTests::scan);
		stub.setExecutor(stubThreads);
		stub.start();
	}

	private static void scan(HttpExchange exchange) throws IOException {
		String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
		boolean search = body.contains("\"filter\"");
		if (!search) {
			quoteFetches.incrementAndGet();
		}
		byte[] response = (search ? SEARCH_JSON : QUOTE_JSON).getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().set("Content-Type", "application/json");
		exchange.sendResponseHeaders(200, response.length);
		try (OutputStream out = exchange.getResponseBody()) {
			out.write(response);
		}
	}

	private static Path serverJar() {
		Path copied = Path.of("target", "spring-boot-ai-stock-mcp-server.jar");
		if (Files.isRegularFile(copied)) {
			return copied;
		}
		Path sibling = Path.of("..", "spring-boot-ai-stock-mcp-server", "target",
				"spring-boot-ai-stock-mcp-server-0.0.1-SNAPSHOT.jar");
		if (Files.isRegularFile(sibling)) {
			return sibling;
		}
		throw new IllegalStateException("The MCP server jar is missing. Run ./mvnw verify from the repository root.");
	}

	private static String javaBinary() {
		return Path.of(System.getProperty("java.home"), "bin", "java").toString();
	}

	private static int freePort() throws IOException {
		try (ServerSocket socket = new ServerSocket(0)) {
			return socket.getLocalPort();
		}
	}

	private static void awaitHealth(Path log) throws Exception {
		HttpRequest health = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + "/actuator/health"))
				.timeout(Duration.ofSeconds(2))
				.GET()
				.build();
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
		while (System.nanoTime() < deadline) {
			if (!server.isAlive()) {
				throw new IllegalStateException("The MCP server exited before it reported UP. See " + log);
			}
			try {
				HttpResponse<String> response = HTTP.send(health, HttpResponse.BodyHandlers.ofString());
				if (response.statusCode() == 200 && response.body().contains("\"status\":\"UP\"")) {
					return;
				}
			}
			catch (IOException ignored) {
			}
			Thread.sleep(200);
		}
		throw new IllegalStateException("The MCP server did not report UP. See " + log);
	}

}
