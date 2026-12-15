package org.example.stock.agent;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * An ask that has already entered the model still receives its answer. A new connection after the connector pauses
 * does not. The application is started here, not by the test context cache: closing that cache makes Spring try to
 * restart a context whose lifecycle processor is already gone.
 */
class GracefulShutdownTests {

	@Test
	void finishesAnAskThatIsAlreadyRunning() throws Exception {
		try (ConfigurableApplicationContext context = start("5s")) {
			ScriptedChatModel model = context.getBean(ScriptedChatModel.class);
			FakeTools tools = context.getBean(FakeTools.class);
			int port = port(context);
			tools.returning("getQuote", Samples.QUOTES_JSON);
			model.script(model.callTool("getQuote", "{\"symbols\":[\"ASELS\"]}"),
					ScriptedChatModel.answer(Samples.ANSWER));
			CountDownLatch entered = new CountDownLatch(1);
			CountDownLatch release = new CountDownLatch(1);
			model.hold(entered, release);
			HttpRequest request = ask(port);
			try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
				Future<HttpResponse<String>> response = executor.submit(() -> HttpClient.newHttpClient()
						.send(request, HttpResponse.BodyHandlers.ofString()));
				assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue();
				Future<?> closing = executor.submit(context::close);
				assertThat(newConnectionsStop(port)).isTrue();
				release.countDown();
				HttpResponse<String> completed = response.get(10, TimeUnit.SECONDS);
				assertThat(completed.statusCode()).isEqualTo(200);
				assertThat(completed.body()).contains(Samples.ANSWER);
				closing.get(10, TimeUnit.SECONDS);
			}
			finally {
				release.countDown();
			}
		}
	}

	static ConfigurableApplicationContext start(String grace) {
		return new SpringApplication(SpringBootAiStockAgentApplication.class, GracefulShutdownFakes.class).run(
				"--spring.ai.openai.api-key=test-key", "--spring.ai.mcp.client.enabled=false",
				"--spring.lifecycle.timeout-per-shutdown-phase=" + grace, "--server.port=0");
	}

	static int port(ConfigurableApplicationContext context) {
		return Integer.parseInt(context.getEnvironment().getProperty("local.server.port"));
	}

	private static boolean newConnectionsStop(int port) throws InterruptedException {
		HttpRequest health = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/actuator/health"))
				.timeout(Duration.ofMillis(500))
				.GET()
				.build();
		HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(500)).build();
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
		while (System.nanoTime() < deadline) {
			try {
				HttpResponse<String> response = client.send(health, HttpResponse.BodyHandlers.ofString());
				if (response.statusCode() != 200) {
					return true;
				}
			}
			catch (HttpConnectTimeoutException | ConnectException ex) {
				return true;
			}
			catch (IOException ex) {
				return true;
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
				throw ex;
			}
			Thread.sleep(50);
		}
		return false;
	}

	private static HttpRequest ask(int port) {
		return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/stocks/ask"))
				.header("Content-Type", "application/json")
				.header(AskUserLimiter.USER_HEADER, "reader")
				.POST(HttpRequest.BodyPublishers.ofString("{\"question\":\"ASELS fiyati\"}"))
				.build();
	}

}
