package org.example.stock.agent;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;

import static org.assertj.core.api.Assertions.assertThat;

/** The agent grace period is the longest ask: deadline, one model call with its retry, and one MCP call. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = { "spring.ai.openai.api-key=test-key",
		"spring.ai.mcp.client.enabled=false" })
class GracefulShutdownSettingsTests {

	@Autowired
	private Environment environment;

	@Test
	void waitsForTheLongestAsk() {
		Duration deadline = environment.getProperty("stocks.ask-deadline", Duration.class);
		Duration modelTimeout = environment.getProperty("spring.ai.openai.timeout", Duration.class);
		int retries = environment.getProperty("spring.ai.openai.max-retries", Integer.class);
		Duration mcpTimeout = environment.getProperty("spring.ai.mcp.client.request-timeout", Duration.class);
		Duration grace = environment.getProperty("spring.lifecycle.timeout-per-shutdown-phase", Duration.class);

		assertThat(environment.getProperty("server.shutdown")).isEqualTo("graceful");
		assertThat(environment.getProperty("spring.ai.anthropic.timeout", Duration.class)).isEqualTo(modelTimeout);
		assertThat(environment.getProperty("spring.ai.anthropic.max-retries", Integer.class)).isEqualTo(retries);
		assertThat(grace).isEqualTo(deadline.plus(modelTimeout.multipliedBy(retries + 1L)).plus(mcpTimeout));
		assertThat(environment.getProperty("management.endpoints.web.exposure.include")).isEqualTo("health,info");
	}

	@TestConfiguration
	static class Tools {

		@Bean
		@Primary
		FakeTools fakeTools() {
			return new FakeTools();
		}

	}

}
