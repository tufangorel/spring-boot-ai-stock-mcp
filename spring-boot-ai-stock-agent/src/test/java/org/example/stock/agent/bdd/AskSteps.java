package org.example.stock.agent.bdd;

import java.util.Map;

import org.example.stock.agent.ScriptedChatModel;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import io.cucumber.datatable.DataTable;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** When and Then steps for {@code POST /api/stocks/ask}. */
public class AskSteps {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final MockMvc mockMvc;

	private final ScriptedChatModel model;

	private final AskScenario scenario;

	AskSteps(MockMvc mockMvc, ScriptedChatModel model, AskScenario scenario) {
		this.mockMvc = mockMvc;
		this.model = model;
		this.scenario = scenario;
	}

	@Given("the request also sends header {string} with {string}")
	public void extraHeader(String name, String value) {
		scenario.headers().put(name, value);
	}

	@When("user {string} asks {string}")
	public void userAsks(String user, String question) throws Exception {
		ask(user, question);
	}

	@When("an ask without X-User-Id asks {string}")
	public void askWithoutUser(String question) throws Exception {
		ask(null, question);
	}

	@When("user {string} asks a question of {int} characters")
	public void userAsksLength(String user, int characters) throws Exception {
		ask(user, "x".repeat(characters));
	}

	@When("user {string} asks {string} {int} times")
	public void userAsksTimes(String user, String question, int times) throws Exception {
		for (int call = 0; call < times; call++) {
			ask(user, question);
		}
	}

	@Then("the response status is {int}")
	public void statusIs(int status) throws Exception {
		status().is(status).match(scenario.result());
	}

	@Then("the response reason is {string}")
	public void reasonIs(String reason) throws Exception {
		status().reason(reason).match(scenario.result());
	}

	@Then("the response reason contains {string}")
	public void reasonContains(String reason) throws Exception {
		status().reason(containsString(reason)).match(scenario.result());
	}

	@Then("the JSON path {string} is {string}")
	public void pathIsText(String path, String value) {
		assertThat(at(path).asString()).isEqualTo(value);
	}

	@Then("the JSON path {string} is {double}")
	public void pathIsNumber(String path, double value) {
		assertThat(at(path).asDouble()).isEqualTo(value);
	}

	@Then("the JSON path {string} is empty")
	public void pathIsEmpty(String path) {
		assertThat(at(path).isEmpty()).isTrue();
	}

	@Then("the JSON path {string} has {int} entries")
	public void pathHasEntries(String path, int entries) {
		assertThat(at(path)).hasSize(entries);
	}

	@Then("the response JSON matches")
	public void jsonMatches(DataTable table) {
		for (Map<String, String> row : table.asMaps()) {
			String path = row.get("path");
			String expected = row.get("value");
			JsonNode node = at(path);
			if ("[]".equals(expected)) {
				assertThat(node.isEmpty()).as(path).isTrue();
			}
			else if (node.isNumber()) {
				assertThat(node.asDouble()).as(path).isEqualTo(Double.parseDouble(expected));
			}
			else {
				assertThat(node.asString()).as(path).isEqualTo(expected);
			}
		}
	}

	@Then("the response carries trace headers")
	public void traceHeaders() {
		assertThat(scenario.result().getResponse().getHeader("X-Trace-Id")).matches("[0-9a-f]{32}");
		assertThat(scenario.result().getResponse().getHeader("X-Span-Id")).matches("[0-9a-f]{16}");
	}

	@Then("the response header {string} is not {string}")
	public void headerIsNot(String name, String value) {
		assertThat(scenario.result().getResponse().getHeader(name)).isNotEqualTo(value);
	}

	@Then("the model was not called")
	public void modelWasNotCalled() {
		assertThat(model.prompts()).isEmpty();
	}

	private void ask(String user, String question) throws Exception {
		if (!scenario.scripted() && !scenario.replies().isEmpty()) {
			model.script(scenario.replies().toArray(AssistantMessage[]::new));
			scenario.markScripted();
		}
		var request = post("/api/stocks/ask").contentType(MediaType.APPLICATION_JSON)
				.content(JSON.writeValueAsString(Map.of("question", question)));
		if (user != null) {
			request.header("X-User-Id", user);
		}
		scenario.headers().forEach(request::header);
		MvcResult result = mockMvc.perform(request).andReturn();
		scenario.setResult(result);
	}

	private JsonNode at(String path) {
		JsonNode current = JSON.readTree(scenario.result().getResponse().getContentAsByteArray());
		String rest = path.startsWith("$.") ? path.substring(2) : path;
		for (String part : rest.split("\\.")) {
			String name = part;
			Integer index = null;
			int bracket = part.indexOf('[');
			if (bracket >= 0) {
				name = part.substring(0, bracket);
				index = Integer.valueOf(part.substring(bracket + 1, part.indexOf(']')));
			}
			if (!name.isEmpty()) {
				current = current.path(name);
			}
			if (index != null) {
				current = current.path(index);
			}
		}
		assertThat(current.isMissingNode()).as(path).isFalse();
		return current;
	}

}
