package org.example.stock.mcp;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

class SharedLoadCacheTests {

	private final MutableClock clock = new MutableClock(Instant.parse("2026-11-06T11:00:00Z"));

	private final SharedLoadCache<String, String> cache = new SharedLoadCache<>(clock, Duration.ofSeconds(60), 3);

	private final AtomicInteger loads = new AtomicInteger();

	private final ExecutorService threads = Executors.newFixedThreadPool(2);

	@AfterEach
	void stopThreads() {
		threads.shutdownNow();
	}

	@Test
	void answersAHitWithoutLoading() {
		assertThat(cache.get("asels", () -> load("ASELS"))).isEqualTo("ASELS");
		assertThat(cache.get("asels", () -> load("other"))).isEqualTo("ASELS");

		assertThat(loads).hasValue(1);
	}

	@Test
	void removesAnEntryWhenItExpires() {
		cache.get("asels", () -> load("ASELS"));
		clock.advance(Duration.ofSeconds(59));
		cache.get("asels", () -> load("ASELS"));
		assertThat(loads).hasValue(1);

		clock.advance(Duration.ofSeconds(1));
		assertThat(cache.size()).isZero();
		assertThat(cache.get("asels", () -> load("ASELS 2"))).isEqualTo("ASELS 2");
		assertThat(loads).hasValue(2);
	}

	@Test
	void keepsAtMostTheConfiguredNumberOfEntries() {
		for (int i = 0; i < 10; i++) {
			String key = "key" + i;
			cache.get(key, () -> load(key));
		}

		assertThat(cache.size()).isEqualTo(3);
	}

	@Test
	void sharesOneLoadBetweenCallersThatMissTogether() throws Exception {
		CountDownLatch loading = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		Future<String> first = threads.submit(() -> cache.get("asels", () -> {
			loading.countDown();
			WaitingCaller.await(release);
			return load("ASELS");
		}));
		assertThat(loading.await(5, TimeUnit.SECONDS)).isTrue();
		Future<String> second = WaitingCaller.start(threads, () -> cache.get("asels", () -> load("second")));

		release.countDown();

		assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo("ASELS");
		assertThat(second.get(5, TimeUnit.SECONDS)).isEqualTo("ASELS");
		assertThat(loads).hasValue(1);
	}

	@Test
	void givesAFailedLoadToEveryCallerOfThatLoadAndDoesNotKeepIt() throws Exception {
		CountDownLatch loading = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		IllegalStateException failure = new IllegalStateException("Symbol search is unavailable");
		Future<String> first = threads.submit(() -> cache.get("asels", () -> {
			loading.countDown();
			WaitingCaller.await(release);
			throw failure;
		}));
		assertThat(loading.await(5, TimeUnit.SECONDS)).isTrue();
		Future<String> second = WaitingCaller.start(threads, () -> cache.get("asels", () -> load("second")));

		release.countDown();

		assertThat(WaitingCaller.failure(first)).isSameAs(failure);
		assertThat(WaitingCaller.failure(second)).isSameAs(failure);
		assertThat(cache.get("asels", () -> load("ASELS"))).isEqualTo("ASELS");
		assertThat(loads).hasValue(1);
	}

	@Test
	void givesAnErrorToEveryCallerOfThatLoad() throws Exception {
		StackOverflowError error = new StackOverflowError();
		CountDownLatch loading = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		Future<String> first = threads.submit(() -> cache.get("asels", () -> {
			loading.countDown();
			WaitingCaller.await(release);
			throw error;
		}));
		assertThat(loading.await(5, TimeUnit.SECONDS)).isTrue();
		Future<String> second = WaitingCaller.start(threads, () -> cache.get("asels", () -> load("second")));

		release.countDown();

		assertThat(WaitingCaller.failure(first)).isSameAs(error);
		assertThat(WaitingCaller.failure(second)).isSameAs(error);
		assertThat(cache.size()).isZero();
	}

	@Test
	void doesNotKeepANullValue() {
		assertThat(cache.get("nope1", () -> null)).isNull();

		assertThat(cache.get("nope1", () -> load("NOPE1"))).isEqualTo("NOPE1");
		assertThat(loads).hasValue(1);
	}

	@Test
	void loadsOnlyTheKeysNoOtherCallerHasAndLeavesMissingKeysOut() {
		cache.get("ASELS", () -> load("ASELS quote"));
		List<List<String>> batches = new ArrayList<>();

		Map<String, String> values = cache.getAll(List.of("THYAO", "ASELS", "NOPE1"), keys -> {
			batches.add(keys);
			return Map.of("THYAO", "THYAO quote");
		});

		assertThat(batches).containsExactly(List.of("THYAO", "NOPE1"));
		assertThat(values).containsExactly(Map.entry("THYAO", "THYAO quote"), Map.entry("ASELS", "ASELS quote"));
		assertThat(cache.getAll(List.of("THYAO", "NOPE1"), keys -> {
			batches.add(keys);
			return Map.of();
		})).containsOnlyKeys("THYAO");
		assertThat(batches).last().isEqualTo(List.of("NOPE1"));
	}

	@Test
	void doesNotCallTheBulkLoaderWhenEveryKeyIsCached() {
		cache.get("ASELS", () -> load("ASELS quote"));

		assertThat(cache.getAll(List.of("ASELS"), keys -> {
			throw new AssertionError("loaded " + keys);
		})).containsExactly(Map.entry("ASELS", "ASELS quote"));
	}

	@Test
	void waitsForAKeyAnotherCallerIsLoadingInABatch() throws Exception {
		CountDownLatch loading = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		Future<String> first = threads.submit(() -> cache.get("ASELS", () -> {
			loading.countDown();
			WaitingCaller.await(release);
			return load("ASELS quote");
		}));
		assertThat(loading.await(5, TimeUnit.SECONDS)).isTrue();
		List<List<String>> batches = new ArrayList<>();
		Future<Map<String, String>> batch = WaitingCaller.start(threads, 
				() -> cache.getAll(List.of("ASELS", "THYAO"), keys -> {
					batches.add(keys);
					return Map.of("THYAO", "THYAO quote");
				}));

		release.countDown();

		assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo("ASELS quote");
		assertThat(batch.get(5, TimeUnit.SECONDS)).containsExactly(Map.entry("ASELS", "ASELS quote"),
				Map.entry("THYAO", "THYAO quote"));
		assertThat(batches).containsExactly(List.of("THYAO"));
	}

	@Test
	void failsEveryKeyOfAFailedBatchAndDoesNotKeepThem() {
		IllegalStateException failure = new IllegalStateException("Quotes are unavailable");

		assertThatIllegalStateException().isThrownBy(() -> cache.getAll(List.of("ASELS", "THYAO"), keys -> {
			throw failure;
		})).isSameAs(failure);
		assertThatExceptionOfType(StackOverflowError.class).isThrownBy(() -> cache.getAll(List.of("ASELS"), keys -> {
			throw new StackOverflowError();
		}));

		assertThat(cache.size()).isZero();
		assertThat(cache.getAll(List.of("ASELS", "THYAO"), keys -> Map.of("ASELS", "a", "THYAO", "t"))).hasSize(2);
	}

	private String load(String value) {
		loads.incrementAndGet();
		return value;
	}

}
