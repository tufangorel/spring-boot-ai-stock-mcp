package org.example.stock.mcp;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.TimeMeter;
import org.springframework.stereotype.Component;

/**
 * Limits the requests that leave this server for TradingView and Yahoo. A request needs an in-flight permit, then a
 * minute permit of its caller, then a minute permit of the process-wide ceiling. A permit that was taken is given back
 * when a later step refuses, and the in-flight permit is held only while the provider is called. Caffeine drops a
 * caller that has not called for one minute, so a rotating {@code X-User-Id} does not grow the map for the life of the
 * process. The application {@link Clock} drives the refill and the expiry.
 */
@Component
class ProviderBudget {

	static final String TOO_MANY = "Too many data requests. Try again in a minute.";

	static final String IN_FLIGHT = "Too many data requests are in progress. Try again shortly.";

	private static final Duration MINUTE = Duration.ofMinutes(1);

	private final Clock clock;

	private final int permitsPerCaller;

	private final Cache<String, Bucket> callers;

	private final Bucket ceiling;

	private final Semaphore inFlight;

	ProviderBudget(Clock clock, StockProperties properties) {
		this.clock = clock;
		this.permitsPerCaller = properties.providerPermitsPerMinute();
		this.callers = Caffeine.newBuilder()
				.expireAfterAccess(MINUTE)
				.ticker(() -> clock.millis() * 1_000_000L)
				.build();
		this.ceiling = bucket(properties.providerPermitsPerMinuteTotal());
		this.inFlight = new Semaphore(properties.providerPermitsInFlight());
	}

	/**
	 * Calls the provider when every permit is available.
	 * @throws IllegalStateException with a sentence the MCP client receives as a tool error when a permit is refused
	 */
	<T> T call(String caller, Supplier<T> providerCall) {
		if (!inFlight.tryAcquire()) {
			throw new IllegalStateException(IN_FLIGHT);
		}
		try {
			spendMinutePermits(caller);
			return providerCall.get();
		}
		finally {
			inFlight.release();
		}
	}

	int cachedCallers() {
		callers.cleanUp();
		return callers.asMap().size();
	}

	int availableInFlight() {
		return inFlight.availablePermits();
	}

	long availableCeiling() {
		return ceiling.getAvailableTokens();
	}

	private void spendMinutePermits(String caller) {
		Bucket callerBucket = callers.get(caller, key -> bucket(permitsPerCaller));
		if (!callerBucket.tryConsume(1)) {
			throw new IllegalStateException(TOO_MANY);
		}
		if (!ceiling.tryConsume(1)) {
			callerBucket.addTokens(1);
			throw new IllegalStateException(TOO_MANY);
		}
	}

	private Bucket bucket(int permits) {
		return Bucket.builder()
				.withCustomTimePrecision(timeMeter(clock))
				.addLimit(limit -> limit.capacity(permits).refillIntervally(permits, MINUTE))
				.build();
	}

	static TimeMeter timeMeter(Clock clock) {
		return new TimeMeter() {
			@Override
			public long currentTimeNanos() {
				return clock.millis() * 1_000_000L;
			}

			@Override
			public boolean isWallClockBased() {
				return true;
			}
		};
	}

}
