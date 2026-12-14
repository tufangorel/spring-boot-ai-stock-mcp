package org.example.stock.loadtest;

import java.time.Duration;

import io.gatling.javaapi.core.Simulation;

import static io.gatling.javaapi.core.CoreDsl.atOnceUsers;
import static io.gatling.javaapi.core.CoreDsl.global;
import static io.gatling.javaapi.core.CoreDsl.scenario;

/**
 * Many callers ask for ASELS at the same moment, before it is cached. One provider request answers all of them.
 */
public class SameKeyBurstSimulation extends Simulation {

	private final LoadSettings settings = LoadSettings.load();

	private final Probe probe = new Probe(settings);

	private final int users = settings.burstUsers();

	{
		setUp(scenario("Same key burst").exec(McpProtocol.session())
				.exec(McpProtocol.tool("getQuote", "{\"symbols\":[\"ASELS\"]}", false))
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
		long providers = probe.finish(users + " callers asked for ASELS");
		if (providers > 2) {
			throw new IllegalStateException("Expected at most 2 provider requests for one shared load, got " + providers
					+ ".");
		}
	}

}
