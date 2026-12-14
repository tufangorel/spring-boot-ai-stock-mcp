package org.example.stock.loadtest;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The server's count of requests that left for TradingView or Yahoo, from its Actuator metric. */
final class ProviderRequests {

	private static final Pattern COUNT = Pattern.compile("\"statistic\"\\s*:\\s*\"COUNT\"\\s*,\\s*\"value\"\\s*:\\s*([0-9.]+)");

	private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

	private final String baseUrl;

	private long atStart;

	ProviderRequests(String baseUrl) {
		this.baseUrl = baseUrl;
	}

	/** Remember the count before the first virtual user runs. A server that has sent nothing has no meter yet. */
	void mark() {
		atStart = read();
	}

	/** How many provider requests the run added. */
	long added() {
		return read() - atStart;
	}

	private long read() {
		HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/actuator/metrics/http.client.requests"))
				.timeout(Duration.ofSeconds(5))
				.GET()
				.build();
		try {
			HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() == 404) {
				return 0;
			}
			Matcher matcher = COUNT.matcher(response.body());
			if (response.statusCode() != 200 || !matcher.find()) {
				throw new IllegalStateException("Could not read http.client.requests (" + response.statusCode() + ").");
			}
			return Math.round(Double.parseDouble(matcher.group(1)));
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Could not read http.client.requests.", ex);
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException("Could not read http.client.requests.", ex);
		}
	}

}
