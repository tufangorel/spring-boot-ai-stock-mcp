package org.example.stock.agent.bdd;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.test.web.servlet.MvcResult;

/** Headers, scripted replies, and the last response for one scenario. */
public class AskScenario {

	private final Map<String, String> headers = new LinkedHashMap<>();

	private final List<AssistantMessage> replies = new ArrayList<>();

	private boolean scripted;

	private MvcResult result;

	void clear() {
		headers.clear();
		replies.clear();
		scripted = false;
		result = null;
	}

	Map<String, String> headers() {
		return headers;
	}

	List<AssistantMessage> replies() {
		return replies;
	}

	boolean scripted() {
		return scripted;
	}

	void markScripted() {
		scripted = true;
	}

	MvcResult result() {
		return result;
	}

	void setResult(MvcResult result) {
		this.result = result;
	}

}
