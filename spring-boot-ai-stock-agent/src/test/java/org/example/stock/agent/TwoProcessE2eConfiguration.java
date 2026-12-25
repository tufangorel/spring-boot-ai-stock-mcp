package org.example.stock.agent;

import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.Tracer;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Scripted model for the two-process check. The MCP client stays real, so there is no fake tool bean. */
@TestConfiguration
class TwoProcessE2eConfiguration {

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

}
