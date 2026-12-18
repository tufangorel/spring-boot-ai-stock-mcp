package org.example.stock.agent.bdd;

import org.example.stock.agent.FakeTools;
import org.example.stock.agent.Samples;
import org.example.stock.agent.ScriptedChatModel;
import org.springframework.ai.chat.messages.AssistantMessage;

import io.cucumber.java.en.Given;

/** Given steps that script the model and the fake MCP tools. */
public class ModelAndToolSteps {

	private final FakeTools tools;

	private final ScriptedChatModel model;

	private final AskScenario scenario;

	ModelAndToolSteps(FakeTools tools, ScriptedChatModel model, AskScenario scenario) {
		this.tools = tools;
		this.model = model;
		this.scenario = scenario;
	}

	@Given("the MCP server returns the {word} sample for {word}")
	public void returnsSample(String sample, String tool) {
		tools.returning(tool, json(sample));
	}

	@Given("the MCP server provides only a {string} tool")
	public void onlyTool(String tool) {
		tools.returning(tool, "{}");
	}

	@Given("the model calls {word} with {string}")
	public void modelCalls(String tool, String arguments) {
		scenario.replies().add(model.callTool(tool, arguments));
	}

	@Given("the model answers with the sample answer")
	public void modelAnswers() {
		scenario.replies().add(ScriptedChatModel.answer(Samples.ANSWER));
		applyScript();
	}

	@Given("the model call fails with {string}")
	public void modelFails(String message) {
		model.failWith(new IllegalStateException(message));
		scenario.markScripted();
	}

	private void applyScript() {
		AssistantMessage[] script = scenario.replies().toArray(AssistantMessage[]::new);
		model.script(script);
		scenario.markScripted();
	}

	private static String json(String sample) {
		return switch (sample) {
			case "symbols" -> Samples.SYMBOLS_JSON;
			case "quotes" -> Samples.QUOTES_JSON;
			case "history" -> Samples.HISTORY_JSON;
			default -> throw new IllegalArgumentException("Unknown sample: " + sample);
		};
	}

}
