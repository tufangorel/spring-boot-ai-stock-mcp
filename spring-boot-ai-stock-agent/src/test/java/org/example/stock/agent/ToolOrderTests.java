package org.example.stock.agent;

import java.lang.reflect.Constructor;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;

import static org.assertj.core.api.Assertions.assertThat;

class ToolOrderTests {

	private final ToolCallback findSymbol = callback("findSymbol");

	private final ToolCallback getQuote = callback("getQuote");

	private final List<ToolCallback> allowed = List.of(findSymbol, getQuote);

	@Test
	void aCapitalTickerIsOfferedEveryTool() {
		assertThat(ToolOrder.hasTicker("ASELS fiyatı ne?")).isTrue();
		assertThat(ToolOrder.hasTicker("TL ve ASELS fiyatı")).isTrue();
		assertThat(ToolOrder.hasTicker("Microsoft fiyatı ne kadar?")).isFalse();
		assertThat(ToolOrder.hasTicker("Aselsan hissesi")).isFalse();
		assertThat(ToolOrder.hasTicker("Aselsan hissesi şu an kaç TL?")).isFalse();
		assertThat(ToolOrder.offer("ASELS fiyatı?", List.of(new AssistantMessage("x")), allowed))
				.containsExactly(findSymbol, getQuote);
	}

	@Test
	void aCompanyNameIsOfferedFindSymbolUntilThatCallReturns() {
		assertThat(ToolOrder.offer("Aselsan hissesi", List.of(new AssistantMessage("x")), allowed))
				.containsExactly(findSymbol);
		ToolResponseMessage other = ToolResponseMessage.builder()
				.responses(List.of(new ToolResponseMessage.ToolResponse("1", "getQuote", "{}")))
				.build();
		assertThat(ToolOrder.offer("Aselsan hissesi", List.of(other), allowed)).containsExactly(findSymbol);

		ToolResponseMessage found = ToolResponseMessage.builder()
				.responses(List.of(new ToolResponseMessage.ToolResponse("1", "getQuote", "{}"),
						new ToolResponseMessage.ToolResponse("2", "findSymbol", "{}")))
				.build();
		assertThat(ToolOrder.offer("Aselsan hissesi", List.of(found), allowed)).containsExactly(findSymbol, getQuote);
	}

	@Test
	void keepsOptionsThatDoNotCarryTheQuestion() {
		ChatOptions plain = ChatOptions.builder().build();
		assertThat(ToolOrder.next(plain, List.of())).isSameAs(plain);

		ToolCallingChatOptions missing = ToolCallingChatOptions.builder().build();
		assertThat(ToolOrder.next(missing, List.of())).isSameAs(missing);

		ToolCallingChatOptions wrongQuestion = ToolCallingChatOptions.builder()
				.toolContext(ToolOrder.QUESTION, 1)
				.toolContext(ToolOrder.ALLOWED, allowed)
				.build();
		assertThat(ToolOrder.next(wrongQuestion, List.of())).isSameAs(wrongQuestion);

		ToolCallingChatOptions wrongTools = ToolCallingChatOptions.builder()
				.toolContext(ToolOrder.QUESTION, "Aselsan hissesi")
				.toolContext(ToolOrder.ALLOWED, "findSymbol")
				.build();
		assertThat(ToolOrder.next(wrongTools, List.of())).isSameAs(wrongTools);

		ToolCallingChatOptions wrongElement = ToolCallingChatOptions.builder()
				.toolContext(ToolOrder.QUESTION, "Aselsan hissesi")
				.toolContext(ToolOrder.ALLOWED, List.of("findSymbol"))
				.build();
		assertThat(ToolOrder.next(wrongElement, List.of())).isSameAs(wrongElement);
	}

	@Test
	void offersTheNextRoundFromTheBookkeepingOnTheOptions() {
		ToolCallingChatOptions options = ToolCallingChatOptions.builder()
				.toolCallbacks(List.of(findSymbol))
				.toolContext(ToolOrder.QUESTION, "Aselsan hissesi")
				.toolContext(ToolOrder.ALLOWED, allowed)
				.build();
		ToolResponseMessage found = ToolResponseMessage.builder()
				.responses(List.of(new ToolResponseMessage.ToolResponse("2", "findSymbol", "{}")))
				.build();

		ToolCallingChatOptions next = (ToolCallingChatOptions) ToolOrder.next(options, List.of(found));

		assertThat(next.getToolCallbacks()).containsExactly(findSymbol, getQuote);
	}

	@Test
	void dropsBookkeepingBeforeTheToolSeesTheContext() {
		assertThat(ToolOrder.withoutBookkeeping(null)).isNull();
		ToolContext plain = new ToolContext(java.util.Map.of("k", "v"));
		assertThat(ToolOrder.withoutBookkeeping(plain)).isSameAs(plain);

		ToolContext questionOnly = new ToolContext(java.util.Map.of(ToolOrder.QUESTION, "Aselsan"));
		assertThat(ToolOrder.withoutBookkeeping(questionOnly).getContext()).isEmpty();

		ToolContext allowedOnly = new ToolContext(java.util.Map.of(ToolOrder.ALLOWED, allowed, "k", "v"));
		assertThat(ToolOrder.withoutBookkeeping(allowedOnly).getContext()).containsOnlyKeys("k");
	}

	@Test
	void isNotConstructedByCallers() throws Exception {
		Constructor<ToolOrder> constructor = ToolOrder.class.getDeclaredConstructor();
		constructor.setAccessible(true);
		assertThat(constructor.newInstance()).isNotNull();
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
