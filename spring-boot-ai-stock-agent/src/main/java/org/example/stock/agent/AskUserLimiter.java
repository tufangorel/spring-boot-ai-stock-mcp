package org.example.stock.agent;

import java.time.Clock;
import java.time.Duration;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.TimeMeter;
import org.springframework.stereotype.Component;

/**
 * One local Bucket4j bucket per {@code X-User-Id}. Caffeine holds the buckets and drops a user who has not called for
 * one minute. The existing {@link Clock} is the time source for the refill and the expiry, so a test moves that clock
 * and both move with it.
 */
@Component
class AskUserLimiter {

	static final String USER_HEADER = "X-User-Id";

	static final String MISSING_USER = "X-User-Id is required.";

	static final String TOO_MANY = "Too many questions. Try again in a minute.";

	private static final Duration MINUTE = Duration.ofMinutes(1);

	private final Cache<String, Bucket> buckets;

	private final Clock clock;

	private final int permits;

	AskUserLimiter(Clock clock, StockAgentProperties properties) {
		this.clock = clock;
		this.permits = properties.askPermitsPerMinute();
		this.buckets = Caffeine.newBuilder()
				.expireAfterAccess(MINUTE)
				.ticker(clockTicker(clock))
				.build();
	}

	boolean tryConsume(String userId) {
		return bucket(userId).tryConsume(1);
	}

	int cachedUsers() {
		buckets.cleanUp();
		return buckets.asMap().size();
	}

	private Bucket bucket(String userId) {
		return buckets.get(userId, id -> Bucket.builder()
				.withCustomTimePrecision(timeMeter(clock))
				.addLimit(limit -> limit.capacity(permits).refillIntervally(permits, MINUTE))
				.build());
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

	private static Ticker clockTicker(Clock clock) {
		return () -> clock.millis() * 1_000_000L;
	}

}
