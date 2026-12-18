package org.example.stock.agent.bdd;

import org.example.stock.agent.FakeTools;
import org.example.stock.agent.ScriptedChatModel;

import io.cucumber.java.Before;

/** Clears the shared model and tools before each scenario. */
public class ScenarioHooks {

	private final FakeTools tools;

	private final ScriptedChatModel model;

	private final AskScenario scenario;

	ScenarioHooks(FakeTools tools, ScriptedChatModel model, AskScenario scenario) {
		this.tools = tools;
		this.model = model;
		this.scenario = scenario;
	}

	@Before
	public void reset() {
		tools.reset();
		model.script();
		scenario.clear();
	}

}
