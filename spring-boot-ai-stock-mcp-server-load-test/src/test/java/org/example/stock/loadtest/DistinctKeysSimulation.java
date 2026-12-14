package org.example.stock.loadtest;

import java.time.Duration;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import io.gatling.javaapi.core.Simulation;

import static io.gatling.javaapi.core.CoreDsl.atOnceUsers;
import static io.gatling.javaapi.core.CoreDsl.global;
import static io.gatling.javaapi.core.CoreDsl.scenario;

/**
 * Every caller searches a different company name, so the cache cannot answer. The provider limits then refuse the
 * rest. Those refusals are the result this run looks for, not a failure. It never runs against the live providers.
 */
public class DistinctKeysSimulation extends Simulation {

	private static final int PER_CALLER_PER_MINUTE = 30;

	private final LoadSettings settings = LoadSettings.load();

	private final Probe probe = new Probe(settings);

	private final int users = settings.distinctUsers();

	private final Iterator<Map<String, Object>> queries = new Iterator<>() {

		private final AtomicInteger sequence = new AtomicInteger();

		@Override
		public boolean hasNext() {
			return true;
		}

		@Override
		public synchronized Map<String, Object> next() {
			return Map.of("query", "load-" + sequence.incrementAndGet());
		}

	};

	{
		settings.refuseDistinctKeys();
		setUp(scenario("Distinct keys").feed(queries).exec(McpProtocol.session())
				.exec(McpProtocol.tool("findSymbol", "{\"query\":\"#{query}\"}", true))
				.injectOpen(atOnceUsers(users)))
				.protocols(McpProtocol.protocol(settings.baseUrl()))
				.maxDuration(Duration.ofMinutes(3))
				.assertions(global().failedRequests().count().is(0L));
	}

	@Override
	public void before() {
		probe.start();
	}

	@Override
	public void after() {
		long providers = probe.finish(users + " different searches, one caller");
		System.out.println("One caller may cause " + PER_CALLER_PER_MINUTE
				+ " provider requests a minute. The searches past that are the tool error, not a failed request.");
		if (providers < 1 || providers > PER_CALLER_PER_MINUTE) {
			throw new IllegalStateException("Expected 1 to " + PER_CALLER_PER_MINUTE + " provider requests, got "
					+ providers + ".");
		}
	}

}
