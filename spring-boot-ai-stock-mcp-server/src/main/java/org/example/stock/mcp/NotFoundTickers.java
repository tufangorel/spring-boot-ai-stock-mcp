package org.example.stock.mcp;

import java.time.Clock;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.stereotype.Component;

/**
 * Tickers a provider has already reported as unknown. An entry lasts {@code stocks.not-found-ttl} and the cache keeps
 * at most {@code stocks.cache-max-entries} of them. The application {@link Clock} drives the expiry, the same way the
 * shared load caches do. A timeout, a provider failure, and a refused permit are not remembered.
 */
@Component
class NotFoundTickers {

	private final Cache<String, Boolean> cache;

	NotFoundTickers(Clock clock, StockProperties properties) {
		this.cache = Caffeine.newBuilder()
				.expireAfterWrite(properties.notFoundTtl())
				.maximumSize(properties.cacheMaxEntries())
				.ticker(() -> clock.millis() * 1_000_000L)
				.executor(Runnable::run)
				.build();
	}

	void remember(String ticker) {
		cache.put(ticker, Boolean.TRUE);
	}

	boolean remembers(String ticker) {
		return cache.getIfPresent(ticker) != null;
	}

	int size() {
		cache.cleanUp();
		return cache.asMap().size();
	}

}
