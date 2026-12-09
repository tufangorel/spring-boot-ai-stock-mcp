package org.example.stock.agent;

import java.util.List;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;

/**
 * Asks for findSymbol in every round and never answers. Unlike {@link ScriptedChatModel}, it leaves running the tool
 * to Spring AI's tool-calling loop, so that loop's limits and advisors apply to every round.
 */
class LoopingChatModel implements ChatModel {

	@Override
	public ChatResponse call(Prompt prompt) {
		AssistantMessage reply = AssistantMessage.builder()
				.content("")
				.toolCalls(List.of(new AssistantMessage.ToolCall("call", "function", "findSymbol",
						"{\"query\":\"Aselsan\"}")))
				.build();
		return new ChatResponse(List.of(new Generation(reply)));
	}

	@Override
	public ChatOptions getOptions() {
		return ToolCallingChatOptions.builder().build();
	}

}
