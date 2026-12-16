package org.example.stock.mcp;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param cacheTtl how long quotes, symbol searches, and histories are reused; the data is delayed anyway
 * @param yahooDelayMinutes Yahoo does not report the delay for Borsa Istanbul, so it is configured
 * @param recordToolPayloads whether the arguments and result of each tool call go into its span and log line
 * @param maxPayloadCharacters recorded arguments and results longer than this are cut
 * @param providerPermitsPerMinute provider requests one {@code X-User-Id} may cause in a minute
 * @param providerPermitsPerMinuteTotal provider requests every caller together may cause in a minute
 * @param providerPermitsInFlight provider requests that may run at the same time
 * @param cacheMaxEntries the most entries each of the quote, symbol search, and history caches keeps, and the most
 * tickers remembered as not found
 * @param listingRefresh how long to wait after one Borsa Istanbul listing load before the next
 * @param listingMaxTickers how many ticker names to ask TradingView for in one listing page
 * @param notFoundTtl how long a ticker Yahoo reported as unknown is answered without calling a provider again
 * @param listingRefreshEnabled whether the server loads the Borsa Istanbul listing on a schedule
 */
@ConfigurationProperties("stocks")
public record StockProperties(
		@DefaultValue("60s") Duration cacheTtl,
		@DefaultValue("3s") Duration connectTimeout,
		@DefaultValue("5s") Duration readTimeout,
		@DefaultValue("https://scanner.tradingview.com") String tradingViewUrl,
		@DefaultValue("https://query1.finance.yahoo.com") String yahooUrl,
		@DefaultValue("Mozilla/5.0 (compatible; spring-boot-ai-stock-mcp-server)") String userAgent,
		@DefaultValue("15") int yahooDelayMinutes,
		@DefaultValue("10") int maxSymbols,
		@DefaultValue("5") int maxMatches,
		@DefaultValue("120") int maxCandles,
		@DefaultValue("true") boolean recordToolPayloads,
		@DefaultValue("4000") int maxPayloadCharacters,
		@DefaultValue("30") int providerPermitsPerMinute,
		@DefaultValue("60") int providerPermitsPerMinuteTotal,
		@DefaultValue("4") int providerPermitsInFlight,
		@DefaultValue("1000") int cacheMaxEntries,
		@DefaultValue("6h") Duration listingRefresh,
		@DefaultValue("5000") int listingMaxTickers,
		@DefaultValue("10m") Duration notFoundTtl,
		@DefaultValue("true") boolean listingRefreshEnabled) {

	public static StockProperties defaults() {
		return new StockProperties(Duration.ofSeconds(60), Duration.ofSeconds(3), Duration.ofSeconds(5),
				"https://scanner.tradingview.com", "https://query1.finance.yahoo.com",
				"Mozilla/5.0 (compatible; spring-boot-ai-stock-mcp-server)", 15, 10, 5, 120, true, 4000, 30, 60, 4,
				1000, Duration.ofHours(6), 5000, Duration.ofMinutes(10), true);
	}

}
