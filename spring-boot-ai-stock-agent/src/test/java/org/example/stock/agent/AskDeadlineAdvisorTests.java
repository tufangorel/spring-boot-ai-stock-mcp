package org.example.stock.agent;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.example.stock.agent.AskUserLimiterTests.MutableClock;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

class AskDeadlineAdvisorTests {

	private static final Instant START = Instant.parse("2026-11-06T12:55:00Z");

	private final MutableClock clock = new MutableClock(START);

	private final AskDeadlineAdvisor advisor = new AskDeadlineAdvisor(START.plusSeconds(60), clock);

	private final ChatClientRequest request = ToolOrderAdvisorTests.request(new Prompt(List.of(new UserMessage("x"))));

	@Test
	void runsInsideTheToolCallingLoop() {
		assertThat(advisor.getName()).isEqualTo("ask deadline");
		assertThat(advisor.getOrder()).isEqualTo(ToolCallingAdvisor.DEFAULT_ORDER + 1);
	}

	@Test
	void callsTheNextRoundBeforeTheDeadline() {
		AtomicReference<ChatClientRequest> forwarded = new AtomicReference<>();
		clock.plus(Duration.ofSeconds(59));

		advisor.adviseCall(request, ToolOrderAdvisorTests.chain(forwarded));

		assertThat(forwarded.get()).isSameAs(request);
	}

	@Test
	void stopsAtTheDeadlineWithoutCallingTheNextRound() {
		AtomicReference<ChatClientRequest> forwarded = new AtomicReference<>();
		clock.plus(Duration.ofSeconds(60));

		assertThatExceptionOfType(AskDeadlineExceededException.class)
				.isThrownBy(() -> advisor.adviseCall(request, ToolOrderAdvisorTests.chain(forwarded)));
		assertThat(forwarded.get()).isNull();
	}

}
