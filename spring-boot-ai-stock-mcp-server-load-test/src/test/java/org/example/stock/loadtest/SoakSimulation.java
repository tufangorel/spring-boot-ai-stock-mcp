package org.example.stock.loadtest;

import java.time.Duration;

import io.gatling.javaapi.core.Simulation;

import static io.gatling.javaapi.core.CoreDsl.constantUsersPerSec;
import static io.gatling.javaapi.core.CoreDsl.global;
import static io.gatling.javaapi.core.CoreDsl.scenario;

/**
 * Two callers keep asking for ASELS at a low rate. Ten minutes shows heap and cache growth that a one-minute run
 * does not. It never runs against the live providers.
 */
public class SoakSimulation extends Simulation {

	static final String QUOTE_CACHE = "stocks.cache.quotes";

	static final String CALLERS = "stocks.budget.callers";

	private final LoadSettings settings = LoadSettings.load();

	private final Probe probe = new Probe(settings);

	private final ServerSample sample = new ServerSample(settings.baseUrl());

	private final int users = settings.soakUsers();

	private final int seconds = settings.soakDurationSeconds();

	private double heapAtStart;

	{
		settings.refuseSoak();
		setUp(scenario("Soak").exec(McpProtocol.session())
				.exec(McpProtocol.tool("getQuote", "{\"symbols\":[\"ASELS\"]}", false))
				.injectOpen(constantUsersPerSec(users).during(Duration.ofSeconds(seconds))))
				.protocols(McpProtocol.protocol(settings.baseUrl()))
				.maxDuration(Duration.ofSeconds(seconds + 120L))
				.assertions(global().failedRequests().count().is(0L));
	}

	@Override
	public void before() {
		probe.start();
		heapAtStart = sample.heapUsed();
		System.out.println("Heap used at start: " + Math.round(heapAtStart) + " bytes.");
	}

	@Override
	public void after() {
		long providers = probe.finish(users + " callers asked for ASELS for " + seconds + " seconds");
		pauseForGc();
		double heapAtEnd = sample.heapUsed();
		double quotes = sample.gauge(QUOTE_CACHE);
		double callers = sample.gauge(CALLERS);
		String health = sample.health();
		System.out.println("Heap used at end: " + Math.round(heapAtEnd) + " bytes.");
		System.out.println("Quote-cache gauge: " + quotes + ". Caller-budget gauge: " + callers + ". Health: " + health
				+ ".");
		// The quote cache expires every 60 seconds, so a ten-minute soak reloads about ten times.
		long maxProviders = Math.max(2, seconds / 60 + 2);
		if (providers > maxProviders) {
			throw new IllegalStateException("Expected at most " + maxProviders + " provider requests, got " + providers
					+ ".");
		}
		if (!"UP".equals(health)) {
			throw new IllegalStateException("Expected health UP, got " + health + ".");
		}
		if (heapAtEnd >= heapAtStart * 2) {
			throw new IllegalStateException("Used heap grew from " + Math.round(heapAtStart) + " to "
					+ Math.round(heapAtEnd) + " bytes.");
		}
		if (quotes > 2) {
			throw new IllegalStateException("Expected the quote-cache gauge to be at most 2, got " + quotes + ".");
		}
		if (callers != 1) {
			throw new IllegalStateException("Expected the caller-budget gauge to stay at one caller, got " + callers
					+ ".");
		}
	}

	/** Used heap includes garbage that has not been collected yet. A short pause lets a collection run. */
	private static void pauseForGc() {
		try {
			Thread.sleep(Duration.ofSeconds(5));
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Interrupted while waiting to sample heap.", ex);
		}
	}

}
