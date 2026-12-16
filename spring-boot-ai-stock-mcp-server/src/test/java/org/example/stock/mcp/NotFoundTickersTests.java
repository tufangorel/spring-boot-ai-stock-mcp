package org.example.stock.mcp;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class NotFoundTickersTests {

	private final MutableClock clock = new MutableClock(Instant.parse("2026-11-06T11:00:00Z"));

	@Test
	void remembersATickerUntilTheTtlPasses() {
		NotFoundTickers memory = new NotFoundTickers(clock, StockProperties.defaults());

		memory.remember("AAPL");

		assertThat(memory.remembers("AAPL")).isTrue();
		assertThat(memory.remembers("ASELS")).isFalse();
		clock.advance(Duration.ofMinutes(10));
		assertThat(memory.remembers("AAPL")).isFalse();
	}

	@Test
	void dropsTickersPastTheSizeCap() {
		StockProperties defaults = StockProperties.defaults();
		StockProperties properties = new StockProperties(defaults.cacheTtl(), defaults.connectTimeout(),
				defaults.readTimeout(), defaults.tradingViewUrl(), defaults.yahooUrl(), defaults.userAgent(),
				defaults.yahooDelayMinutes(), defaults.maxSymbols(), defaults.maxMatches(), defaults.maxCandles(),
				defaults.recordToolPayloads(), defaults.maxPayloadCharacters(), defaults.providerPermitsPerMinute(),
				defaults.providerPermitsPerMinuteTotal(), defaults.providerPermitsInFlight(), 1,
				defaults.listingRefresh(), defaults.listingMaxTickers(), defaults.notFoundTtl(),
				defaults.listingRefreshEnabled());
		NotFoundTickers memory = new NotFoundTickers(clock, properties);

		for (int i = 0; i < 50; i++) {
			memory.remember("T" + i);
		}

		assertThat(memory.size()).isEqualTo(1);
	}

}
