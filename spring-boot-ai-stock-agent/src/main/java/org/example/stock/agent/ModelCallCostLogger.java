package org.example.stock.agent;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.observation.contextpropagation.ObservationThreadLocalAccessor;
import io.micrometer.tracing.Tracer;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.EmptyUsage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

/**
 * Writes one INFO line for each call to the chat model, with the configured model, the tools that response requested,
 * the token counts, and an estimated cost when the model id has a configured price. A stream writes its line when it
 * completes, and none when it fails or is cancelled.
 */
class ModelCallCostLogger implements ChatModel {

	private static final Log logger = LogFactory.getLog(ModelCallCostLogger.class);

	private final ChatModel delegate;

	private final SelectedChatModel selectedChatModel;

	private final ObservationRegistry observations;

	private final Tracer tracer;

	private final ModelPriceProperties prices;

	ModelCallCostLogger(ChatModel delegate, SelectedChatModel selectedChatModel, ObservationRegistry observations,
			Tracer tracer, ModelPriceProperties prices) {
		this.delegate = delegate;
		this.selectedChatModel = selectedChatModel;
		this.observations = observations;
		this.tracer = tracer;
		this.prices = prices;
	}

	ChatModel delegate() {
		return delegate;
	}

	@Override
	public ChatResponse call(Prompt prompt) {
		Observation observation = startObservation();
		try (Observation.Scope scope = observation.openScope()) {
			ChatResponse response = delegate.call(prompt);
			if (response != null) {
				logger.info(line(toolNames(response), response.getMetadata().getUsage()));
			}
			return response;
		}
		catch (RuntimeException ex) {
			observation.error(ex);
			throw ex;
		}
		finally {
			observation.stop();
		}
	}

	/** Each subscription gets its own observation, tool names, and usage. */
	@Override
	public Flux<ChatResponse> stream(Prompt prompt) {
		return Flux.defer(() -> {
			Observation observation = startObservation();
			List<String> toolNames = new ArrayList<>();
			AtomicReference<Usage> lastUsage = new AtomicReference<>();
			return delegate.stream(prompt)
					.doOnNext(response -> {
						toolNames.addAll(toolNames(response));
						Usage usage = response.getMetadata().getUsage();
						if (reported(usage)) {
							lastUsage.set(usage);
						}
					})
					.doOnComplete(() -> {
						try (Observation.Scope scope = observation.openScope()) {
							logger.info(line(toolNames, lastUsage.get()));
						}
					})
					.doOnError(observation::error)
					.doFinally(signal -> observation.stop())
					.contextWrite(context -> context.put(ObservationThreadLocalAccessor.KEY, observation));
		});
	}

	@Override
	public ChatOptions getOptions() {
		return delegate.getOptions();
	}

	@Override
	@Deprecated
	public ChatOptions getDefaultOptions() {
		return delegate.getDefaultOptions();
	}

	private Observation startObservation() {
		return Observation.createNotStarted("agent.model.call", observations)
				.contextualName("agent model call")
				.start();
	}

	private String line(List<String> toolNames, Usage usage) {
		Integer input = tokens(usage, true);
		Integer output = tokens(usage, false);
		StringBuilder line = new StringBuilder("Agent model call model=").append(selectedChatModel.label())
				.append(" tools=").append(String.join(",", toolNames))
				.append(" inputTokens=").append(input == null ? "" : input)
				.append(" outputTokens=").append(output == null ? "" : output);
		if (input != null && output != null) {
			BigDecimal cost = prices.cost(modelId(selectedChatModel.label()), input, output);
			if (cost != null) {
				line.append(" estimatedCostUsd=").append(cost.toPlainString());
			}
		}
		AskTraceIds.append(line, tracer);
		return line.toString();
	}

	/** {@link EmptyUsage} means the response did not report any. */
	private static boolean reported(Usage usage) {
		return usage != null && !(usage instanceof EmptyUsage);
	}

	/** Prompt and completion tokens, or null when the response did not report them. */
	private static Integer tokens(Usage usage, boolean input) {
		if (!reported(usage)) {
			return null;
		}
		return input ? usage.getPromptTokens() : usage.getCompletionTokens();
	}

	private static List<String> toolNames(ChatResponse response) {
		List<String> names = new ArrayList<>();
		for (Generation generation : response.getResults()) {
			AssistantMessage output = generation.getOutput();
			if (output != null && output.hasToolCalls()) {
				for (AssistantMessage.ToolCall toolCall : output.getToolCalls()) {
					names.add(toolCall.name());
				}
			}
		}
		return names;
	}

	/** The model id in {@code openai/gpt-6.1-sol}, or the whole label when it has no slash. */
	private static String modelId(String label) {
		int slash = label.lastIndexOf('/');
		return slash < 0 ? label : label.substring(slash + 1);
	}

}
