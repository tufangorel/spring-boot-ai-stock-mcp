package org.example.stock.agent;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The shipped tool-call limits stop a model that never stops asking for a tool. */
@SpringBootTest(properties = { "spring.ai.openai.api-key=test-key", "spring.ai.mcp.client.enabled=false" })
@AutoConfigureMockMvc
@Import(AskToolLimitTests.Looping.class)
class AskToolLimitTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private FakeTools tools;

	@Test
	void aModelThatKeepsCallingFindSymbolIsStoppedAfterThreeCalls() throws Exception {
		tools.returning("findSymbol", Samples.SYMBOLS_JSON);

		mockMvc.perform(post("/api/stocks/ask").header(AskUserLimiter.USER_HEADER, "looper")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"question\":\"Aselsan hissesi kaç TL?\"}"))
				.andExpect(status().isBadGateway())
				.andExpect(status().reason(
						startsWith(StockAgent.TOOL_LIMIT + "Tool call limit (3) exceeded for tool 'findSymbol'")));

		assertThat(tools.inputs()).hasSize(3);
	}

	@TestConfiguration
	static class Looping {

		@Bean
		@Primary
		ChatModel loopingChatModel() {
			return new LoopingChatModel();
		}

		@Bean
		@Primary
		FakeTools fakeTools() {
			return new FakeTools();
		}

	}

}
