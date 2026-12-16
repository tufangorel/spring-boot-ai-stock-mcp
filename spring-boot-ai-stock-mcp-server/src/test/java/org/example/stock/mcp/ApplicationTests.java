package org.example.stock.mcp;

import java.time.Duration;

import org.example.stock.mcp.provider.TradingViewClient;
import org.example.stock.mcp.provider.YahooClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = { "spring.ai.mcp.client.enabled=false", "stocks.listing-refresh-enabled=false" })
class ApplicationTests {

	@Autowired
	private ApplicationContext context;

	@Autowired
	private StockProperties properties;

	@Test
	void wiresTheProvidersWithTheConfiguredLimits() {
		assertThat(context.getBean(TradingViewClient.class)).isNotNull();
		assertThat(context.getBean(YahooClient.class)).isNotNull();
		assertThat(context.getBean(ListedTickers.class)).isNotNull();
		assertThat(context.getBean(NotFoundTickers.class)).isNotNull();
		assertThat(context.getBeanNamesForType(ListingSchedule.class)).isEmpty();
		StockProperties defaults = StockProperties.defaults();
		assertThat(defaults.listingRefresh()).isEqualTo(Duration.ofHours(6));
		assertThat(defaults.listingMaxTickers()).isEqualTo(5000);
		assertThat(defaults.notFoundTtl()).isEqualTo(Duration.ofMinutes(10));
		assertThat(defaults.listingRefreshEnabled()).isTrue();
		assertThat(properties).isEqualTo(new StockProperties(defaults.cacheTtl(), defaults.connectTimeout(),
				defaults.readTimeout(), defaults.tradingViewUrl(), defaults.yahooUrl(), defaults.userAgent(),
				defaults.yahooDelayMinutes(), defaults.maxSymbols(), defaults.maxMatches(), defaults.maxCandles(),
				defaults.recordToolPayloads(), defaults.maxPayloadCharacters(), defaults.providerPermitsPerMinute(),
				defaults.providerPermitsPerMinuteTotal(), defaults.providerPermitsInFlight(),
				defaults.cacheMaxEntries(), defaults.listingRefresh(), defaults.listingMaxTickers(),
				defaults.notFoundTtl(), false));
		assertThat(properties.cacheMaxEntries()).isEqualTo(1000);
	}

}
