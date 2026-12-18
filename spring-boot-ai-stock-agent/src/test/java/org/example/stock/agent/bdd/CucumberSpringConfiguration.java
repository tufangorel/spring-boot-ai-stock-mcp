package org.example.stock.agent.bdd;

import org.example.stock.agent.AgentTestDoubles;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.boot.test.context.TestConfiguration;

import io.cucumber.spring.CucumberContextConfiguration;
import io.cucumber.spring.ScenarioScope;

/** One Spring context for every scenario. The rate-limit buckets live here, so each scenario uses its own user id. */
@CucumberContextConfiguration
@SpringBootTest(properties = { "spring.ai.openai.api-key=test-key", "spring.ai.mcp.client.enabled=false" })
@AutoConfigureMockMvc
@Import({ AgentTestDoubles.class, CucumberSpringConfiguration.ScenarioBeans.class })
public class CucumberSpringConfiguration {

	@TestConfiguration
	static class ScenarioBeans {

		@Bean
		@ScenarioScope
		AskScenario askScenario() {
			return new AskScenario();
		}

	}

}
