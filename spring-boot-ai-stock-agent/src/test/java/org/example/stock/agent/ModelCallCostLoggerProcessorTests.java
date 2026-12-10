package org.example.stock.agent;

import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.Tracer;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(OutputCaptureExtension.class)
class ModelCallCostLoggerProcessorTests {

	private final ModelCallCostLoggerProcessor processor = processor(new ModelPriceProperties(
			Map.of("gpt-6.1-sol", new ModelPrice(new BigDecimal("3"), new BigDecimal("15")))));

	@Test
	void wrapsTheProviderModelWithTheBoundPrices(CapturedOutput output) {
		OpenAiChatModel openAi = mock(OpenAiChatModel.class);
		when(openAi.call(any(Prompt.class))).thenReturn(new ChatResponse(
				List.of(new Generation(new AssistantMessage("done"))),
				ChatResponseMetadata.builder().usage(new DefaultUsage(1_000_000, 1_000_000)).build()));

		ChatModel wrapped = (ChatModel) processor.postProcessAfterInitialization(openAi, "openAiChatModel");
		wrapped.call(new Prompt("ASELS fiyati"));

		assertThat(wrapped).isInstanceOf(ModelCallCostLogger.class);
		assertThat(output).contains("estimatedCostUsd=18.000000");
	}

	@Test
	void leavesOtherBeansAsTheyAre() {
		Object bean = new Object();

		assertThat(processor.postProcessAfterInitialization(bean, "other")).isSameAs(bean);
	}

	private static ModelCallCostLoggerProcessor processor(ModelPriceProperties prices) {
		StaticListableBeanFactory beans = new StaticListableBeanFactory();
		beans.addBean("selectedChatModel", new SelectedChatModel("openai/gpt-6.1-sol"));
		beans.addBean("observationRegistry", ObservationRegistry.NOOP);
		beans.addBean("tracer", Tracer.NOOP);
		beans.addBean("modelPriceProperties", prices);
		return new ModelCallCostLoggerProcessor(beans.getBeanProvider(SelectedChatModel.class),
				beans.getBeanProvider(ObservationRegistry.class), beans.getBeanProvider(Tracer.class),
				beans.getBeanProvider(ModelPriceProperties.class));
	}

}
