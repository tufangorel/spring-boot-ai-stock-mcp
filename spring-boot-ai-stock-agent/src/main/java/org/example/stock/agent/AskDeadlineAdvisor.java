package org.example.stock.agent;

import java.time.Clock;
import java.time.Instant;

import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;

/**
 * Stops an ask before its next model round once the deadline has passed. Its order is one past
 * {@link ToolCallingAdvisor}, so that advisor's loop calls this advisor before every model round. A round that is
 * already running is not interrupted.
 */
final class AskDeadlineAdvisor implements CallAdvisor {

	static final int ORDER = ToolCallingAdvisor.DEFAULT_ORDER + 1;

	private final Instant deadline;

	private final Clock clock;

	AskDeadlineAdvisor(Instant deadline, Clock clock) {
		this.deadline = deadline;
		this.clock = clock;
	}

	@Override
	public String getName() {
		return "ask deadline";
	}

	@Override
	public int getOrder() {
		return ORDER;
	}

	@Override
	public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
		if (!clock.instant().isBefore(deadline)) {
			throw new AskDeadlineExceededException();
		}
		return chain.nextCall(request);
	}

}
