package org.example.stock.agent;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.context.ConfigurableApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A model round that outlives the grace period keeps Tomcat up until that period ends. The application is started
 * here, not by the test context cache, because closing that cache makes Spring try to restart it.
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class GracefulShutdownGracePeriodTests {

	@Test
	void waitsUntilTheGracePeriodEnds() throws Exception {
		// The running agent waits 140s for an in-flight model round. This test uses 30s so ./mvnw verify does not
		// wait out that full grace period. Tomcat still stays up until this shorter period ends.
		try (ConfigurableApplicationContext context = GracefulShutdownTests.start("30s")) {
			ScriptedChatModel model = context.getBean(ScriptedChatModel.class);
			FakeTools tools = context.getBean(FakeTools.class);
			int port = GracefulShutdownTests.port(context);
			tools.returning("getQuote", Samples.QUOTES_JSON);
			model.script(model.callTool("getQuote", "{\"symbols\":[\"ASELS\"]}"),
					ScriptedChatModel.answer(Samples.ANSWER));
			CountDownLatch entered = new CountDownLatch(1);
			CountDownLatch release = new CountDownLatch(1);
			model.hold(entered, release);
			HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/stocks/ask"))
					.timeout(Duration.ofSeconds(50))
					.header("Content-Type", "application/json")
					.header(AskUserLimiter.USER_HEADER, "reader")
					.POST(HttpRequest.BodyPublishers.ofString("{\"question\":\"ASELS fiyati\"}"))
					.build();
			try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
				Future<HttpResponse<String>> response = executor.submit(() -> HttpClient.newHttpClient()
						.send(request, HttpResponse.BodyHandlers.ofString()));
				assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue();
				Instant started = Instant.now();
				Future<?> closing = executor.submit(context::close);
				TimeUnit.SECONDS.sleep(3);
				assertThat(closing.isDone()).isFalse();
				assertThat(response.isDone()).isFalse();
				closing.get(50, TimeUnit.SECONDS);
				Duration elapsed = Duration.between(started, Instant.now());
				assertThat(elapsed).isGreaterThanOrEqualTo(Duration.ofSeconds(30));
				assertThat(elapsed).isLessThan(Duration.ofSeconds(45));
				assertThat(answerArrived(response)).isFalse();
			}
			finally {
				release.countDown();
			}
		}
	}

	private static boolean answerArrived(Future<HttpResponse<String>> response) throws InterruptedException {
		try {
			return response.get(5, TimeUnit.SECONDS).statusCode() == 200;
		}
		catch (ExecutionException | TimeoutException ex) {
			return false;
		}
	}

}
