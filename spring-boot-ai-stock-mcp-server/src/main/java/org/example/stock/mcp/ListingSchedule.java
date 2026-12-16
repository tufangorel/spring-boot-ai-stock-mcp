package org.example.stock.mcp;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Loads the Borsa Istanbul ticker list when the server starts, then again after each
 * {@code stocks.listing-refresh}. The first load runs on the scheduler thread. Health can report up before it
 * finishes, and until a complete list is installed a request is answered as it was before. Tests set
 * {@code stocks.listing-refresh-enabled=false} so they do not call TradingView.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "stocks.listing-refresh-enabled", havingValue = "true", matchIfMissing = true)
class ListingSchedule {

	private final ListedTickers listedTickers;

	ListingSchedule(ListedTickers listedTickers) {
		this.listedTickers = listedTickers;
	}

	@Scheduled(initialDelay = 0, fixedDelayString = "${stocks.listing-refresh}")
	void refresh() {
		listedTickers.refresh();
	}

}
