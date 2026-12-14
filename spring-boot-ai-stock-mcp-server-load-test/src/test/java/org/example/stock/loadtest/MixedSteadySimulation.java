package org.example.stock.loadtest;

import java.time.Duration;

import io.gatling.javaapi.core.Simulation;

import static io.gatling.javaapi.core.CoreDsl.constantUsersPerSec;
import static io.gatling.javaapi.core.CoreDsl.exec;
import static io.gatling.javaapi.core.CoreDsl.global;
import static io.gatling.javaapi.core.CoreDsl.percent;
import static io.gatling.javaapi.core.CoreDsl.scenario;

/**
 * A steady mix of the three tools. After the first miss of each key, the cache answers and the provider count stays
 * flat.
 */
public class MixedSteadySimulation extends Simulation {

	private final LoadSettings settings = LoadSettings.load();

	private final Probe probe = new Probe(settings);

	private final int perSecond = settings.usersPerSecond();

	private final int seconds = settings.durationSeconds();

	{
		setUp(scenario("Mixed steady load").exec(McpProtocol.session()).randomSwitch()
				.on(percent(34.0).then(exec(McpProtocol.tool("findSymbol", "{\"query\":\"turk hava\"}", false))),
						percent(33.0).then(exec(McpProtocol.tool("getQuote", "{\"symbols\":[\"ASELS\",\"THYAO\"]}", false))),
						percent(33.0).then(exec(McpProtocol.tool("getHistory", "{\"symbol\":\"ASELS\",\"range\":\"1d\"}", false))))
				.injectOpen(constantUsersPerSec(perSecond).during(Duration.ofSeconds(seconds))))
				.protocols(McpProtocol.protocol(settings.baseUrl()))
				.maxDuration(Duration.ofSeconds(seconds + 120L))
				.assertions(global().failedRequests().count().is(0L),
						global().responseTime().percentile(95.0).lt(settings.live() ? 15_000 : 5_000),
						global().responseTime().percentile(99.0).lt(settings.live() ? 30_000 : 15_000));
	}

	@Override
	public void before() {
		probe.start();
	}

	@Override
	public void after() {
		long providers = probe.finish(perSecond + " callers each second for " + seconds + " seconds");
		long asked = (long) perSecond * seconds;
		System.out.println("The cache answered about " + Math.max(0, asked - providers)
				+ " of these callers without a new provider request.");
	}

}
