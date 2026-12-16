package org.example.stock.mcp;

import java.util.Set;

import org.example.stock.mcp.provider.ProviderRetry;
import org.example.stock.mcp.provider.TradingViewClient;
import org.example.stock.mcp.provider.TradingViewClient.Listing;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClientException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ListedTickersTests {

	private final TradingViewClient tradingView = mock(TradingViewClient.class);

	private final ListedTickers listed = new ListedTickers(tradingView, new ProviderRetry(), StockProperties.defaults());

	@Test
	void rejectsNothingUntilAListIsLoaded() {
		assertThat(listed.isUnlisted("AAPL")).isFalse();
		assertThat(listed.isUnlisted("ASELS")).isFalse();
	}

	@Test
	void aLoadedListRejectsAMissingTickerAndAcceptsAListedOne() {
		when(tradingView.listedTickers(5000)).thenReturn(new Listing(Set.of("ASELS", "THYAO"), 2));

		listed.refresh();

		assertThat(listed.isUnlisted("AAPL")).isTrue();
		assertThat(listed.isUnlisted("ASELS")).isFalse();
	}

	@Test
	void aFailedRefreshKeepsThePreviousList() {
		when(tradingView.listedTickers(5000)).thenReturn(new Listing(Set.of("ASELS"), 1));
		listed.refresh();
		when(tradingView.listedTickers(5000)).thenThrow(new RestClientException("down"));

		listed.refresh();

		assertThat(listed.isUnlisted("AAPL")).isTrue();
		assertThat(listed.isUnlisted("ASELS")).isFalse();
	}

	@Test
	void anIncompleteListIsNotInstalled() {
		when(tradingView.listedTickers(5000)).thenReturn(new Listing(Set.of("ASELS"), 1));
		listed.refresh();
		when(tradingView.listedTickers(5000)).thenReturn(new Listing(Set.of("THYAO"), 2));

		listed.refresh();

		assertThat(listed.isUnlisted("AAPL")).isTrue();
		assertThat(listed.isUnlisted("THYAO")).isTrue();
		assertThat(listed.isUnlisted("ASELS")).isFalse();
	}

	@Test
	void anEmptyListIsNotInstalled() {
		when(tradingView.listedTickers(5000)).thenReturn(new Listing(Set.of(), 0));

		listed.refresh();

		assertThat(listed.isUnlisted("ASELS")).isFalse();
	}

	@Test
	void theScheduleRefreshesTheList() {
		ListedTickers tickers = mock(ListedTickers.class);

		new ListingSchedule(tickers).refresh();

		verify(tickers).refresh();
	}

}
