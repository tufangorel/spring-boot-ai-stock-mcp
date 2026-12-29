package org.example.stock.loadtest;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads health, used heap, and the cache-size gauges from the running MCP server. */
final class ServerSample {

	private static final Pattern VALUE = Pattern
			.compile("\"statistic\"\\s*:\\s*\"VALUE\"\\s*,\\s*\"value\"\\s*:\\s*([0-9.]+(?:[eE][+-]?[0-9]+)?)");

	private static final Pattern STATUS = Pattern.compile("\"status\"\\s*:\\s*\"([^\"]+)\"");

	private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

	private final String baseUrl;

	ServerSample(String baseUrl) {
		this.baseUrl = baseUrl;
	}

	String health() {
		Matcher matcher = STATUS.matcher(get("/actuator/health"));
		if (!matcher.find()) {
			throw new IllegalStateException("Could not read health.");
		}
		return matcher.group(1);
	}

	double heapUsed() {
		return value("/actuator/metrics/jvm.memory.used?tag=area:heap");
	}

	double gauge(String name) {
		return value("/actuator/metrics/" + name);
	}

	private double value(String path) {
		Matcher matcher = VALUE.matcher(get(path));
		if (!matcher.find()) {
			throw new IllegalStateException("Could not read " + path + ".");
		}
		return Double.parseDouble(matcher.group(1));
	}

	private String get(String path) {
		HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + path))
				.timeout(Duration.ofSeconds(5))
				.GET()
				.build();
		try {
			HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() != 200) {
				throw new IllegalStateException("Could not read " + path + " (" + response.statusCode() + ").");
			}
			return response.body();
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Could not read " + path + ".", ex);
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException("Could not read " + path + ".", ex);
		}
	}

}
