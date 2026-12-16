package org.example.stock.loadtest;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * TradingView and Yahoo, answered from the recorded responses the server tests already keep. A quote batch and a
 * symbol search, and a listing scan are the same path; the request body tells them apart. The chart path serves a
 * quote or a history from the interval.
 */
final class StubProvider {

	private final int latencyMillis;

	private final AtomicLong requests = new AtomicLong();

	private HttpServer server;

	private ExecutorService threads;

	StubProvider(int latencyMillis) {
		this.latencyMillis = latencyMillis;
	}

	void start() throws IOException {
		byte[] quotes = resource("tradingview-quotes.json");
		byte[] search = resource("tradingview-search.json");
		byte[] listing = resource("tradingview-listing.json");
		byte[] quote = resource("yahoo-quote.json");
		byte[] history = resource("yahoo-history.json");
		threads = Executors.newVirtualThreadPerTaskExecutor();
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", LoadSettings.STUB_PORT), 0);
		server.createContext("/turkey/scan", exchange -> {
			String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
			respond(exchange, scan(body, search, listing, quotes));
		});
		server.createContext("/v8/finance/chart", exchange -> {
			String query = exchange.getRequestURI().getRawQuery();
			respond(exchange, query != null && query.contains("interval=1d") ? quote : history);
		});
		server.setExecutor(threads);
		server.start();
	}

	private static byte[] scan(String body, byte[] search, byte[] listing, byte[] quotes) {
		if (body.contains("\"filter\"")) {
			return search;
		}
		if (body.contains("\"name\"") && !body.contains("\"symbols\"")) {
			return listing;
		}
		return quotes;
	}

	long requests() {
		return requests.get();
	}

	void stop() {
		if (server != null) {
			server.stop(0);
		}
		if (threads != null) {
			threads.shutdownNow();
		}
	}

	private void respond(HttpExchange exchange, byte[] body) throws IOException {
		requests.incrementAndGet();
		if (latencyMillis > 0) {
			try {
				Thread.sleep(latencyMillis);
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
			}
		}
		exchange.getResponseHeaders().set("Content-Type", "application/json");
		exchange.sendResponseHeaders(200, body.length);
		try (OutputStream out = exchange.getResponseBody()) {
			out.write(body);
		}
	}

	private static byte[] resource(String name) throws IOException {
		try (InputStream in = StubProvider.class.getResourceAsStream("/recorded/" + name)) {
			if (in == null) {
				throw new IllegalStateException("Missing recorded response " + name + ".");
			}
			return in.readAllBytes();
		}
	}

}
