package org.example.stock.agent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;

/**
 * Which stock tools a model round may see. A capital ticker, the same shape {@link StockCue} already treats as a
 * ticker, is offered every tool. A question without one is offered only {@code findSymbol} until that call has
 * returned in the conversation.
 */
final class ToolOrder {

	static final String QUESTION = "stock.toolOrder.question";

	static final String ALLOWED = "stock.toolOrder.allowed";

	private static final String FIND_SYMBOL = "findSymbol";

	/** A ticker written in capitals, such as {@code ASELS}. {@code Microsoft} and {@code Aselsan} are not tickers. */
	private static final Pattern TICKER = Pattern.compile("(?<![\\p{L}])\\p{Lu}{2,6}(?![\\p{L}])");

	private ToolOrder() {
	}

	static List<ToolCallback> offer(String question, List<Message> messages, List<ToolCallback> allowed) {
		if (hasTicker(question) || findSymbolReturned(messages)) {
			return List.copyOf(allowed);
		}
		return allowed.stream().filter(callback -> FIND_SYMBOL.equals(callback.getToolDefinition().name())).toList();
	}

	static boolean hasTicker(String question) {
		Matcher matcher = TICKER.matcher(question);
		while (matcher.find()) {
			if (!"TL".equals(matcher.group())) {
				return true;
			}
		}
		return false;
	}

	/**
	 * The options for the next scripted round. The real model returns after one reply, so
	 * {@link ToolOrderAdvisor} sets the tools again; this method is what the scripted loop uses between replies.
	 */
	static ChatOptions next(ChatOptions options, List<Message> messages) {
		if (!(options instanceof ToolCallingChatOptions toolOptions)) {
			return options;
		}
		Map<String, Object> context = toolOptions.getToolContext();
		if (context == null || !(context.get(QUESTION) instanceof String question)
				|| !(context.get(ALLOWED) instanceof List<?> callbacks)) {
			return options;
		}
		List<ToolCallback> allowed = new ArrayList<>();
		for (Object callback : callbacks) {
			if (!(callback instanceof ToolCallback tool)) {
				return options;
			}
			allowed.add(tool);
		}
		return toolOptions.mutate().toolCallbacks(offer(question, messages, allowed)).toolContext(context).build();
	}

	/** Drops the bookkeeping entries so they are not sent on to the MCP server as tool metadata. */
	static ToolContext withoutBookkeeping(ToolContext toolContext) {
		if (toolContext == null) {
			return null;
		}
		Map<String, Object> context = toolContext.getContext();
		if (!context.containsKey(QUESTION) && !context.containsKey(ALLOWED)) {
			return toolContext;
		}
		Map<String, Object> copy = new HashMap<>(context);
		copy.remove(QUESTION);
		copy.remove(ALLOWED);
		return new ToolContext(copy);
	}

	private static boolean findSymbolReturned(List<Message> messages) {
		for (Message message : messages) {
			if (message instanceof ToolResponseMessage toolResponse) {
				for (ToolResponseMessage.ToolResponse response : toolResponse.getResponses()) {
					if (FIND_SYMBOL.equals(response.name())) {
						return true;
					}
				}
			}
		}
		return false;
	}

}
