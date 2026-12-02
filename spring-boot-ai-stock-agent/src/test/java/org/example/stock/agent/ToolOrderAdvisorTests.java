package org.example.stock.agent;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;

import static org.assertj.core.api.Assertions.assertThat;

class ToolOrderAdvisorTests {

	@Test
	void runsInsideTheToolCallingLoop() {
		ToolOrderAdvisor advisor = new ToolOrderAdvisor("ASELS fiyatı?", List.of());

		assertThat(advisor.getName()).isEqualTo("tool order");
		assertThat(advisor.getOrder()).isEqualTo(ToolCallingAdvisor.DEFAULT_ORDER + 1);
	}

	@Test
	void leavesAPromptWithoutToolOptionsUnchanged() {
		ToolOrderAdvisor advisor = new ToolOrderAdvisor("Aselsan hissesi", List.of());
		Prompt prompt = new Prompt(List.of(new AssistantMessage("x")), ChatOptions.builder().build());
		AtomicReference<ChatClientRequest> forwarded = new AtomicReference<>();

		advisor.adviseCall(request(prompt), chain(forwarded));

		assertThat(forwarded.get().prompt()).isSameAs(prompt);
	}

	@Test
	void keepsAnExistingToolContextAndOffersFindSymbolOnly() {
		ToolCallback findSymbol = callback("findSymbol");
		ToolCallback getQuote = callback("getQuote");
		ToolCallingChatOptions options = ToolCallingChatOptions.builder()
				.toolCallbacks(findSymbol, getQuote)
				.toolContext("trace", "abc")
				.build();
		Prompt prompt = new Prompt(List.of(new AssistantMessage("x")), options);
		AtomicReference<ChatClientRequest> forwarded = new AtomicReference<>();

		new ToolOrderAdvisor("Aselsan hissesi", List.of(findSymbol, getQuote)).adviseCall(request(prompt),
				chain(forwarded));

		ToolCallingChatOptions ordered = (ToolCallingChatOptions) forwarded.get().prompt().getOptions();
		assertThat(ordered.getToolCallbacks()).containsExactly(findSymbol);
		assertThat(ordered.getToolContext()).containsEntry("trace", "abc")
				.containsEntry(ToolOrder.QUESTION, "Aselsan hissesi")
				.containsKey(ToolOrder.ALLOWED);
	}

	private static ChatClientRequest request(Prompt prompt) {
		return ChatClientRequest.builder().prompt(prompt).build();
	}

	private static CallAdvisorChain chain(AtomicReference<ChatClientRequest> forwarded) {
		return new CallAdvisorChain() {

			@Override
			public ChatClientResponse nextCall(ChatClientRequest chatClientRequest) {
				forwarded.set(chatClientRequest);
				return ChatClientResponse.builder().build();
			}

			@Override
			public List<CallAdvisor> getCallAdvisors() {
				return List.of();
			}

			@Override
			public CallAdvisorChain copy(CallAdvisor after) {
				return this;
			}
		};
	}

	private static ToolCallback callback(String name) {
		return new ToolCallback() {

			@Override
			public org.springframework.ai.tool.definition.ToolDefinition getToolDefinition() {
				return FakeTools.definition(name);
			}

			@Override
			public String call(String toolInput) {
				return "{}";
			}
		};
	}

}
