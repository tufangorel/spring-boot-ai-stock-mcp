package org.example.stock.agent;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.Tracer;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Scripted model and fake MCP tools shared by the agent Spring tests and the Cucumber suite. */
@TestConfiguration
public class AgentTestDoubles {

	@Bean
	ScriptedChatModel scriptedChatModel() {
		return new ScriptedChatModel();
	}

	@Bean
	@Primary
	ModelCallCostLogger loggingModel(ScriptedChatModel scripted, SelectedChatModel selected,
			ObservationRegistry observations, Tracer tracer, ModelPriceProperties prices) {
		return new ModelCallCostLogger(scripted, selected, observations, tracer, prices);
	}

	@Bean
	@Primary
	FakeTools fakeTools() {
		return new FakeTools();
	}

	@Bean
	@Primary
	Clock fixedClock() {
		return Clock.fixed(Instant.parse("2026-11-06T12:55:00Z"), ZoneOffset.UTC);
	}

}
