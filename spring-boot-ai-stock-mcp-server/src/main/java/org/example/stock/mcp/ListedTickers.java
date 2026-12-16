package org.example.stock.mcp;

import java.util.Set;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.example.stock.mcp.provider.ProviderRetry;
import org.example.stock.mcp.provider.TradingViewClient;
import org.example.stock.mcp.provider.TradingViewClient.Listing;
import org.springframework.stereotype.Component;

/**
 * The Borsa Istanbul tickers TradingView listed on its last complete scan. One immutable snapshot is replaced only
 * when a refresh returns every name it reported. A failed or incomplete refresh keeps the previous snapshot, and
 * with no snapshot a ticker is not treated as unlisted, so a TradingView outage answers the way it did before. The
 * refresh is this server's own request: it uses the provider retry and does not spend a caller's permit.
 */
@Component
class ListedTickers {

	private static final Log logger = LogFactory.getLog(ListedTickers.class);

	private final TradingViewClient tradingView;

	private final ProviderRetry providerRetry;

	private final int maxTickers;

	private volatile Set<String> tickers;

	ListedTickers(TradingViewClient tradingView, ProviderRetry providerRetry, StockProperties properties) {
		this.tradingView = tradingView;
		this.providerRetry = providerRetry;
		this.maxTickers = properties.listingMaxTickers();
	}

	void refresh() {
		Listing listing;
		try {
			listing = providerRetry.execute("TradingView listing", () -> tradingView.listedTickers(maxTickers));
		}
		catch (RuntimeException ex) {
			logger.warn("TradingView listing refresh failed, keeping the previous list: " + ex.getMessage());
			return;
		}
		if (listing.tickers().isEmpty() || listing.totalCount() > listing.tickers().size()) {
			logger.warn("TradingView listing is incomplete (" + listing.tickers().size() + " of "
					+ listing.totalCount() + "), keeping the previous list");
			return;
		}
		this.tickers = Set.copyOf(listing.tickers());
		logger.info("Borsa Istanbul listing loaded, " + tickers.size() + " tickers");
	}

	/** True only when a complete list is loaded and does not contain {@code ticker}. */
	boolean isUnlisted(String ticker) {
		Set<String> current = this.tickers;
		return current != null && !current.contains(ticker);
	}

}
