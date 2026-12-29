package org.example.stock.mcp;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.example.stock.mcp.StockData.Quote;
import org.example.stock.mcp.provider.ProviderRetry;
import org.example.stock.mcp.provider.TradingViewClient;
import org.example.stock.mcp.provider.YahooClient;
import org.junit.jupiter.api.Test;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

class CacheSizeMetricsTests {

	private final MutableClock clock = new MutableClock(Instant.parse("2026-11-06T11:00:00Z"));

	private final TradingViewClient tradingView = mock(TradingViewClient.class);

	private final YahooClient yahoo = mock(YahooClient.class);

	private final ProviderRetry providerRetry = new ProviderRetry(new RetryTemplate(RetryPolicy.builder()
			.maxRetries(1)
			.predicate(ProviderRetry::isRetryable)
			.build()));

	private final ListedTickers listed = new ListedTickers(tradingView, providerRetry, StockProperties.defaults());

	private final NotFoundTickers notFound = new NotFoundTickers(clock, StockProperties.defaults());

	private final ProviderBudget budget = new ProviderBudget(clock, StockProperties.defaults());

	private final QuoteService quotes = new QuoteService(tradingView, yahoo, providerRetry, budget,
			new MarketClock(clock), StockProperties.defaults(), listed, notFound, clock);

	@Test
	void reportsTheQuoteNotFoundAndCallerSizes() {
		SimpleMeterRegistry meters = new SimpleMeterRegistry();
		new CacheSizeMetrics(meters, quotes, notFound, budget);

		assertThat(gauge(meters, CacheSizeMetrics.QUOTES)).isZero();
		assertThat(gauge(meters, CacheSizeMetrics.NOT_FOUND)).isZero();
		assertThat(gauge(meters, CacheSizeMetrics.CALLERS)).isZero();

		given(tradingView.quotes(List.of("ASELS"), true)).willReturn(List.of(new Quote("ASELS", "Aselsan", 330.75, "TRY",
				1.75, 0.53, 329.5, 335.75, 325.25, 30437685L, OffsetDateTime.parse("2026-11-06T15:40:11+03:00"), 15,
				"TradingView", true)));
		quotes.quotes("ada", List.of("ASELS"));
		notFound.remember("AAPL");
		budget.call("ada", () -> 1);

		assertThat(quotes.quoteCacheSize()).isEqualTo(1);
		assertThat(gauge(meters, CacheSizeMetrics.QUOTES)).isEqualTo(1);
		assertThat(gauge(meters, CacheSizeMetrics.NOT_FOUND)).isEqualTo(1);
		assertThat(gauge(meters, CacheSizeMetrics.CALLERS)).isEqualTo(1);
	}

	private static double gauge(SimpleMeterRegistry meters, String name) {
		return meters.get(name).gauge().value();
	}

}
