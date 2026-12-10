package org.example.stock.agent;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.observation.contextpropagation.ObservationThreadLocalAccessor;
import io.micrometer.observation.tck.TestObservationRegistry;
import io.micrometer.observation.tck.TestObservationRegistryAssert;
import io.micrometer.tracing.Tracer;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.EmptyUsage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import reactor.core.publisher.Flux;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(OutputCaptureExtension.class)
class ModelCallCostLoggerTests {

	private static final Prompt PROMPT = new Prompt("secret-question");

	private static final ChatOptions OPTIONS = ChatOptions.builder().model("gpt-6.1-sol").temperature(0.2).build();

	static final ModelPriceProperties PRICES = new ModelPriceProperties(Map.of(
			"gpt-6.1-sol", new ModelPrice(new BigDecimal("2"), new BigDecimal("10")),
			"claude-fable-5-2", new ModelPrice(new BigDecimal("8"), new BigDecimal("40"))));

	@Test
	void logsOnePricedLinePerCallForTheDefaultOpenAiModel(CapturedOutput output) {
		ChatResponse response = response(tool("findSymbol"), usage(840, 40));
		ModelCallCostLogger logger = logger("openai/gpt-6.1-sol", new FixedModel(response, null, OPTIONS));

		assertThat(logger.call(PROMPT)).isSameAs(response);
		assertThat(logger.call(PROMPT)).isSameAs(response);

		assertThat(output).contains(
				"Agent model call model=openai/gpt-6.1-sol tools=findSymbol inputTokens=840 outputTokens=40 estimatedCostUsd=0.002080");
		assertThat(output).doesNotContain("secret-question");
		assertThat(count(output, "Agent model call")).isEqualTo(2);
	}

	@Test
	void logsTheAnthropicListPrice(CapturedOutput output) {
		ModelCallCostLogger logger = logger("anthropic/claude-fable-5-2",
				new FixedModel(response(new AssistantMessage("done"), usage(900, 60)), null, OPTIONS));

		logger.call(PROMPT);

		assertThat(output).contains(
				"Agent model call model=anthropic/claude-fable-5-2 tools= inputTokens=900 outputTokens=60 estimatedCostUsd=0.009600");
	}

	@Test
	void pricesAModelIdThatHasNoProviderPrefix(CapturedOutput output) {
		ModelCallCostLogger logger = logger("gpt-6.1-sol",
				new FixedModel(response(new AssistantMessage("done"), usage(0, 0)), null, OPTIONS));

		logger.call(PROMPT);

		assertThat(output).contains(
				"Agent model call model=gpt-6.1-sol tools= inputTokens=0 outputTokens=0 estimatedCostUsd=0.000000");
	}

	@Test
	void leavesTheCostUnsetForAnUnknownModel(CapturedOutput output) {
		AssistantMessage tools = AssistantMessage.builder()
				.content("")
				.toolCalls(List.of(new AssistantMessage.ToolCall("1", "function", "findSymbol", "{}"),
						new AssistantMessage.ToolCall("2", "function", "getQuote", "{}")))
				.build();
		ModelCallCostLogger logger = logger("openai/gpt-4o-mini",
				new FixedModel(response(tools, usage(10, 2)), null, OPTIONS));

		logger.call(PROMPT);

		assertThat(output).contains(
				"Agent model call model=openai/gpt-4o-mini tools=findSymbol,getQuote inputTokens=10 outputTokens=2");
		assertThat(output).doesNotContain("estimatedCostUsd");
	}

	@Test
	void leavesTokensUnsetWhenTheResponseReportsNone(CapturedOutput output) {
		ChatResponse empty = new ChatResponse(List.of(new Generation(new AssistantMessage("done"))));
		ChatResponse explicitNull = new ChatResponse(List.of(new Generation(new AssistantMessage("done"))),
				ChatResponseMetadata.builder().usage(null).build());
		ChatResponse nullCounts = new ChatResponse(List.of(new Generation(new AssistantMessage("done"))),
				ChatResponseMetadata.builder().usage(usage(null, null)).build());
		FixedModel model = new FixedModel(empty, null, OPTIONS);
		ModelCallCostLogger logger = logger("openai/gpt-6.1-sol", model);

		logger.call(PROMPT);
		model.response = explicitNull;
		logger.call(PROMPT);
		model.response = nullCounts;
		logger.call(PROMPT);

		assertThat(count(output, "inputTokens= outputTokens=")).isEqualTo(3);
		assertThat(output).doesNotContain("estimatedCostUsd");
	}

	@Test
	void doesNotLogWhenTheCallFailsOrReturnsNothing(CapturedOutput output) {
		ModelCallCostLogger failing = logger("openai/gpt-6.1-sol",
				new FixedModel(null, new IllegalStateException("401 Unauthorized"), OPTIONS));
		ModelCallCostLogger empty = logger("openai/gpt-6.1-sol", new FixedModel(null, null, OPTIONS));

		assertThatThrownBy(() -> failing.call(PROMPT)).isInstanceOf(IllegalStateException.class)
				.hasMessage("401 Unauthorized");
		assertThat(empty.call(PROMPT)).isNull();

		assertThat(output).doesNotContain("Agent model call");
	}

	@Test
	void usesTheConfiguredPrice(CapturedOutput output) {
		ModelPriceProperties prices = new ModelPriceProperties(
				Map.of("gpt-6.1-sol", new ModelPrice(new BigDecimal("4"), new BigDecimal("20"))));
		ModelCallCostLogger logger = new ModelCallCostLogger(
				new FixedModel(response(new AssistantMessage("done"), usage(840, 40)), null, OPTIONS),
				new SelectedChatModel("openai/gpt-6.1-sol"), ObservationRegistry.NOOP, Tracer.NOOP, prices);

		logger.call(PROMPT);

		assertThat(output).contains("inputTokens=840 outputTokens=40 estimatedCostUsd=0.004160");
	}

	@Test
	void leavesTheCostUnsetWhenNoPriceIsConfigured(CapturedOutput output) {
		ModelCallCostLogger logger = new ModelCallCostLogger(
				new FixedModel(response(new AssistantMessage("done"), usage(840, 40)), null, OPTIONS),
				new SelectedChatModel("openai/gpt-6.1-sol"), ObservationRegistry.NOOP, Tracer.NOOP,
				new ModelPriceProperties(Map.of()));

		logger.call(PROMPT);

		assertThat(output).contains("Agent model call model=openai/gpt-6.1-sol tools= inputTokens=840 outputTokens=40")
				.doesNotContain("estimatedCostUsd");
	}

	@Test
	void answersAndLeavesTheCostUnsetWhenOnlyTheInputPriceIsConfigured(CapturedOutput output) {
		ModelPriceProperties prices = new Binder(new MapConfigurationPropertySource(
				Map.of("stocks.model-prices[gpt-4o-mini].input-per-million", "0.15")))
				.bind("stocks", ModelPriceProperties.class)
				.get();
		ChatResponse response = response(new AssistantMessage("done"), usage(10, 2));
		ModelCallCostLogger logger = new ModelCallCostLogger(new FixedModel(response, null, OPTIONS),
				new SelectedChatModel("openai/gpt-4o-mini"), ObservationRegistry.NOOP, Tracer.NOOP, prices);

		assertThat(logger.call(PROMPT)).isSameAs(response);

		assertThat(output).contains("Agent model call model=openai/gpt-4o-mini tools= inputTokens=10 outputTokens=2")
				.doesNotContain("estimatedCostUsd");
	}

	@Test
	void delegatesTheOptions() {
		FixedModel model = new FixedModel(null, null, OPTIONS);
		ModelCallCostLogger logger = logger("openai/gpt-6.1-sol", model);

		assertThat(logger.getOptions()).isSameAs(OPTIONS);
		assertThat(logger.getDefaultOptions()).isSameAs(OPTIONS);
		assertThat(logger.delegate()).isSameAs(model);
	}

	@Test
	void observesAStreamAndWritesOneLineWhenItCompletes(CapturedOutput output) {
		TestObservationRegistry observations = TestObservationRegistry.create();
		AtomicReference<Object> observationInContext = new AtomicReference<>();
		List<ChatResponse> chunks = List.of(response(tool("findSymbol"), new EmptyUsage()),
				response(new AssistantMessage("ASELS"), null), response(new AssistantMessage(" 330,75 TL"), usage(840, 40)));
		ModelCallCostLogger logger = logger("openai/gpt-6.1-sol", new StreamingModel(Flux.deferContextual(context -> {
			observationInContext.set(context.get(ObservationThreadLocalAccessor.KEY));
			return Flux.fromIterable(chunks);
		})), observations);

		assertThat(logger.stream(PROMPT).collectList().block()).containsExactlyElementsOf(chunks);

		assertThat(output).contains(
				"Agent model call model=openai/gpt-6.1-sol tools=findSymbol inputTokens=840 outputTokens=40 estimatedCostUsd=0.002080");
		assertThat(count(output, "Agent model call")).isEqualTo(1);
		TestObservationRegistryAssert.assertThat(observations)
				.hasSingleObservationThat()
				.hasNameEqualTo("agent.model.call")
				.hasContextualNameEqualTo("agent model call")
				.hasBeenStarted()
				.hasBeenStopped()
				.doesNotHaveError();
		assertThat(observationInContext.get()).isInstanceOf(Observation.class);
	}

	@Test
	void recordsAStreamErrorWithoutALine(CapturedOutput output) {
		TestObservationRegistry observations = TestObservationRegistry.create();
		IllegalStateException failure = new IllegalStateException("stream broke");
		ModelCallCostLogger logger = logger("openai/gpt-6.1-sol", new StreamingModel(
				Flux.concat(Flux.just(response(tool("findSymbol"), usage(1, 1))), Flux.error(failure))), observations);

		assertThatThrownBy(() -> logger.stream(PROMPT).collectList().block()).isSameAs(failure);

		assertThat(output).doesNotContain("Agent model call");
		TestObservationRegistryAssert.assertThat(observations)
				.hasSingleObservationThat()
				.hasBeenStopped()
				.hasError(failure);
	}

	@Test
	void stopsACancelledStreamWithoutALine(CapturedOutput output) {
		TestObservationRegistry observations = TestObservationRegistry.create();
		ChatResponse first = response(new AssistantMessage("ASELS"), null);
		ModelCallCostLogger logger = logger("openai/gpt-6.1-sol", new StreamingModel(
				Flux.just(first, response(new AssistantMessage(" 330,75 TL"), usage(840, 40)))), observations);

		assertThat(logger.stream(PROMPT).take(1).collectList().block()).containsExactly(first);

		assertThat(output).doesNotContain("Agent model call");
		TestObservationRegistryAssert.assertThat(observations)
				.hasSingleObservationThat()
				.hasBeenStopped()
				.doesNotHaveError();
	}

	@Test
	void leavesTokensUnsetWhenAStreamReportsNone(CapturedOutput output) {
		ModelCallCostLogger logger = logger("openai/gpt-6.1-sol",
				new StreamingModel(Flux.just(response(new AssistantMessage("done"), null))));

		logger.stream(PROMPT).blockLast();

		assertThat(output).contains("Agent model call model=openai/gpt-6.1-sol tools= inputTokens= outputTokens=")
				.doesNotContain("estimatedCostUsd");
	}

	@Test
	void writesOneLineForEachSubscription(CapturedOutput output) {
		TestObservationRegistry observations = TestObservationRegistry.create();
		ModelCallCostLogger logger = logger("openai/gpt-6.1-sol",
				new StreamingModel(Flux.just(response(tool("getQuote"), usage(10, 2)))), observations);
		Flux<ChatResponse> stream = logger.stream(PROMPT);

		stream.blockLast();
		stream.blockLast();

		assertThat(count(output, "Agent model call model=openai/gpt-6.1-sol tools=getQuote inputTokens=10 outputTokens=2"))
				.isEqualTo(2);
		TestObservationRegistryAssert.assertThat(observations)
				.hasNumberOfObservationsWithNameEqualTo("agent.model.call", 2);
	}

	private static ModelCallCostLogger logger(String label, ChatModel delegate) {
		return logger(label, delegate, ObservationRegistry.NOOP);
	}

	private static ModelCallCostLogger logger(String label, ChatModel delegate, ObservationRegistry observations) {
		return new ModelCallCostLogger(delegate, new SelectedChatModel(label), observations, Tracer.NOOP, PRICES);
	}

	private static ChatResponse response(AssistantMessage message, Usage usage) {
		return new ChatResponse(List.of(new Generation(message)), ChatResponseMetadata.builder().usage(usage).build());
	}

	private static AssistantMessage tool(String name) {
		return AssistantMessage.builder()
				.content("")
				.toolCalls(List.of(new AssistantMessage.ToolCall("1", "function", name, "{}")))
				.build();
	}

	private static Usage usage(Integer input, Integer output) {
		return new Usage() {
			@Override
			public Integer getPromptTokens() {
				return input;
			}

			@Override
			public Integer getCompletionTokens() {
				return output;
			}

			@Override
			public Object getNativeUsage() {
				return null;
			}
		};
	}

	private static int count(CharSequence output, String text) {
		String textOutput = output.toString();
		int count = 0;
		int from = 0;
		while ((from = textOutput.indexOf(text, from)) >= 0) {
			count++;
			from += text.length();
		}
		return count;
	}

	private static final class FixedModel implements ChatModel {

		private ChatResponse response;

		private final RuntimeException failure;

		private final ChatOptions options;

		private FixedModel(ChatResponse response, RuntimeException failure, ChatOptions options) {
			this.response = response;
			this.failure = failure;
			this.options = options;
		}

		@Override
		public ChatResponse call(Prompt prompt) {
			if (failure != null) {
				throw failure;
			}
			return response;
		}

		@Override
		public ChatOptions getOptions() {
			return options;
		}

	}

	private static final class StreamingModel implements ChatModel {

		private final Flux<ChatResponse> chunks;

		private StreamingModel(Flux<ChatResponse> chunks) {
			this.chunks = chunks;
		}

		@Override
		public ChatResponse call(Prompt prompt) {
			throw new UnsupportedOperationException("This model only streams");
		}

		@Override
		public Flux<ChatResponse> stream(Prompt prompt) {
			return chunks;
		}

	}

}
