package org.example.stock.mcp;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A live MCP session against a provider that hangs, resets, or returns junk. The tool call must fail, {@code /mcp}
 * must not answer 500, and the server must stay up.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "spring.ai.mcp.client.enabled=false", "stocks.listing-refresh-enabled=false" })
class FaultInjectionTests {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static final FaultPeer PEER = new FaultPeer();

	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

	@LocalServerPort
	private int port;

	private McpSyncClient client;

	@DynamicPropertySource
	static void providerUrls(DynamicPropertyRegistry registry) throws IOException {
		PEER.start();
		registry.add("stocks.trading-view-url", PEER::baseUrl);
		registry.add("stocks.yahoo-url", PEER::baseUrl);
	}

	@AfterAll
	static void stopPeer() {
		PEER.stop();
	}

	@BeforeEach
	void connect() {
		HttpClientStreamableHttpTransport transport = HttpClientStreamableHttpTransport
				.builder("http://127.0.0.1:" + port)
				.build();
		client = McpClient.sync(transport).requestTimeout(Duration.ofSeconds(30)).build();
		client.initialize();
	}

	@AfterEach
	void close() {
		client.closeGracefully();
	}

	@Test
	void returnsAToolErrorWhenTheProviderHangs() throws Exception {
		assertQuoteFault(FaultPeer.Mode.HANG);
	}

	@Test
	void returnsAToolErrorWhenTheProviderResets() throws Exception {
		assertQuoteFault(FaultPeer.Mode.RESET);
	}

	@Test
	void returnsAToolErrorWhenTheProviderReturnsJunk() throws Exception {
		assertQuoteFault(FaultPeer.Mode.MALFORMED);
	}

	private void assertQuoteFault(FaultPeer.Mode mode) throws Exception {
		PEER.mode(mode);

		CallToolResult result = client.callTool(new CallToolRequest("getQuote", Map.of("symbols", List.of("ASELS"))));

		assertThat(result.isError()).isTrue();
		assertThat(text(result)).contains("Quotes are unavailable");
		assertThat(mcpStatus()).isNotEqualTo(500);
		assertThat(health().path("status").asText()).isEqualTo("UP");
		assertThat(client.listTools().tools()).extracting(tool -> tool.name())
				.contains("getQuote");
	}

	private int mcpStatus() throws Exception {
		HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/mcp"))
				.timeout(Duration.ofSeconds(10))
				.header("Accept", "application/json, text/event-stream")
				.header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString("""
						{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"fault-injection","version":"1"}}}"""))
				.build();
		return HTTP.send(request, HttpResponse.BodyHandlers.ofString()).statusCode();
	}

	private JsonNode health() {
		return JSON.readTree(RestClient.create()
				.get()
				.uri("http://127.0.0.1:" + port + "/actuator/health")
				.retrieve()
				.body(String.class));
	}

	private static String text(CallToolResult result) {
		return ((TextContent) result.content().getFirst()).text();
	}

	/** One local peer whose behavior each test selects: hang, reset, or HTTP 200 with a body that is not JSON. */
	static final class FaultPeer {

		enum Mode {
			HANG, RESET, MALFORMED
		}

		private final List<Socket> held = new CopyOnWriteArrayList<>();

		private volatile Mode mode = Mode.HANG;

		private ServerSocket server;

		void start() throws IOException {
			server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
			Thread.ofVirtual().start(this::accept);
		}

		void mode(Mode mode) {
			this.mode = mode;
		}

		String baseUrl() {
			return "http://127.0.0.1:" + server.getLocalPort();
		}

		void stop() {
			held.forEach(FaultPeer::closeQuietly);
			held.clear();
			closeQuietly(server);
		}

		private void accept() {
			while (server != null && !server.isClosed()) {
				try {
					Socket socket = server.accept();
					Thread.ofVirtual().start(() -> handle(socket));
				}
				catch (IOException ex) {
					if (server.isClosed()) {
						return;
					}
				}
			}
		}

		private void handle(Socket socket) {
			Mode current = mode;
			try {
				if (current == Mode.RESET) {
					socket.close();
					return;
				}
				if (current == Mode.HANG) {
					held.add(socket);
					return;
				}
				drainRequest(socket.getInputStream());
				byte[] body = "not-json".getBytes(StandardCharsets.US_ASCII);
				OutputStream out = socket.getOutputStream();
				out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: " + body.length
						+ "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
				out.write(body);
				out.flush();
			}
			catch (IOException ignored) {
			}
			finally {
				if (current != Mode.HANG) {
					closeQuietly(socket);
				}
			}
		}

		private static void drainRequest(InputStream in) throws IOException {
			byte[] buffer = new byte[1024];
			int read = in.read(buffer);
			if (read < 0) {
				return;
			}
			String header = new String(buffer, 0, read, StandardCharsets.US_ASCII);
			int split = header.indexOf("\r\n\r\n");
			int contentLength = contentLength(header);
			int already = split < 0 ? 0 : read - (split + 4);
			while (already < contentLength) {
				int more = in.read(buffer);
				if (more < 0) {
					return;
				}
				already += more;
			}
		}

		private static int contentLength(String header) {
			for (String line : header.split("\r\n")) {
				if (line.toLowerCase().startsWith("content-length:")) {
					return Integer.parseInt(line.substring("content-length:".length()).trim());
				}
			}
			return 0;
		}

		private static void closeQuietly(ServerSocket server) {
			if (server != null) {
				try {
					server.close();
				}
				catch (IOException ignored) {
				}
			}
		}

		private static void closeQuietly(Socket socket) {
			try {
				socket.close();
			}
			catch (IOException ignored) {
			}
		}

	}

}
