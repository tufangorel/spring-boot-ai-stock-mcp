package org.example.stock.agent;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;

/**
 * Sets the tool callbacks for one model round. Its order is one past {@link ToolCallingAdvisor}, so that advisor's
 * loop calls this advisor before every model round.
 */
final class ToolOrderAdvisor implements CallAdvisor {

	static final int ORDER = ToolCallingAdvisor.DEFAULT_ORDER + 1;

	private final String question;

	private final List<ToolCallback> allowed;

	ToolOrderAdvisor(String question, List<ToolCallback> allowed) {
		this.question = question;
		this.allowed = List.copyOf(allowed);
	}

	@Override
	public String getName() {
		return "tool order";
	}

	@Override
	public int getOrder() {
		return ORDER;
	}

	@Override
	public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
		Prompt prompt = request.prompt();
		if (!(prompt.getOptions() instanceof ToolCallingChatOptions options)) {
			return chain.nextCall(request);
		}
		Map<String, Object> context = new HashMap<>();
		if (options.getToolContext() != null) {
			context.putAll(options.getToolContext());
		}
		context.put(ToolOrder.QUESTION, question);
		context.put(ToolOrder.ALLOWED, allowed);
		ToolCallingChatOptions ordered = options.mutate()
				.toolCallbacks(ToolOrder.offer(question, prompt.getInstructions(), allowed))
				.toolContext(context)
				.build();
		ChatClientRequest next = ChatClientRequest.builder()
				.prompt(new Prompt(prompt.getInstructions(), ordered))
				.context(request.context())
				.build();
		return chain.nextCall(next);
	}

}
