package org.example.stock.mcp;

import java.net.ConnectException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.example.stock.mcp.StockData.History;
import org.example.stock.mcp.StockData.Quote;
import org.example.stock.mcp.StockData.Quotes;
import org.example.stock.mcp.StockData.SymbolMatch;
import org.example.stock.mcp.StockData.SymbolMatches;
import org.example.stock.mcp.provider.ProviderRetry;
import org.example.stock.mcp.provider.TradingViewClient;
import org.example.stock.mcp.provider.TradingViewClient.Listing;
import org.example.stock.mcp.provider.YahooClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class QuoteServiceTests {

	/** Friday 2026-11-06 14:00 in Istanbul, while the market is open. */
	private final MutableClock clock = new MutableClock(Instant.parse("2026-11-06T11:00:00Z"));

	private final TradingViewClient tradingView = mock(TradingViewClient.class);

	private final YahooClient yahoo = mock(YahooClient.class);

	/** No delay between attempts, so the retry tests stay fast. */
	private final ProviderRetry providerRetry = new ProviderRetry(new RetryTemplate(RetryPolicy.builder()
			.maxRetries(1)
			.delay(Duration.ZERO)
			.predicate(ProviderRetry::isRetryable)
			.build()));

	private static final String ADA = "ada";

	private static final String NOT_LISTED = "No Borsa Istanbul stock has the ticker AAPL. "
			+ "Use findSymbol to look it up by company name.";

	private final ListedTickers listed = new ListedTickers(tradingView, providerRetry, StockProperties.defaults());

	private final NotFoundTickers notFound = new NotFoundTickers(clock, StockProperties.defaults());

	private final ProviderBudget budget = new ProviderBudget(clock, StockProperties.defaults());

	private final QuoteService service = new QuoteService(tradingView, yahoo, providerRetry, budget,
			new MarketClock(clock), StockProperties.defaults(), listed, notFound, clock);

	@Test
	void takesQuotesFromTradingViewInTheRequestedOrder() {
		given(tradingView.quotes(List.of("THYAO", "ASELS"), true))
				.willReturn(List.of(quote("ASELS", "TradingView"), quote("THYAO", "TradingView")));

		Quotes quotes = service.quotes(ADA, List.of("thyao", "BIST:ASELS", "ASELS.IS"));

		assertThat(quotes.quotes()).extracting(Quote::symbol).containsExactly("THYAO", "ASELS");
		assertThat(quotes.notFound()).isEmpty();
		verifyNoInteractions(yahoo);
	}

	@Test
	void asksYahooForTickersTradingViewDoesNotKnow() {
		given(tradingView.quotes(List.of("ASELS", "NEWCO", "NOPE1"), true)).willReturn(List.of(quote("ASELS", "TradingView")));
		given(yahoo.quote("NEWCO", true)).willReturn(Optional.of(quote("NEWCO", "Yahoo Finance")));
		given(yahoo.quote("NOPE1", true)).willReturn(Optional.empty());

		Quotes quotes = service.quotes(ADA, List.of("ASELS", "NEWCO", "NOPE1"));

		assertThat(quotes.quotes()).extracting(Quote::source).containsExactly("TradingView", "Yahoo Finance");
		assertThat(quotes.notFound()).containsExactly("NOPE1");
		verify(yahoo, never()).quote("ASELS", true);
	}

	@Test
	void fallsBackToYahooWhenTradingViewFails() {
		given(tradingView.quotes(anyList(), anyBoolean())).willThrow(timeout("TradingView timed out"));
		given(yahoo.quote("ASELS", true)).willReturn(Optional.of(quote("ASELS", "Yahoo Finance")));

		assertThat(service.quotes(ADA, List.of("ASELS")).quotes()).extracting(Quote::source)
				.containsExactly("Yahoo Finance");
		verify(tradingView, times(1)).quotes(anyList(), anyBoolean());
	}

	@Test
	void reportsATickerAsNotFoundWhenOnlyYahooFails() {
		given(tradingView.quotes(anyList(), anyBoolean())).willReturn(List.of());
		given(yahoo.quote("NOPE1", true)).willThrow(timeout("Yahoo timed out"));

		assertThat(service.quotes(ADA, List.of("NOPE1")).notFound()).containsExactly("NOPE1");
		verify(yahoo, times(1)).quote("NOPE1", true);
	}

	@Test
	void failsWhenBothProvidersFail() {
		given(tradingView.quotes(anyList(), anyBoolean())).willThrow(timeout("TradingView timed out"));
		given(yahoo.quote("ASELS", true)).willThrow(timeout("Yahoo timed out"));

		assertThatIllegalStateException().isThrownBy(() -> service.quotes(ADA, List.of("ASELS")))
				.withMessage("Quotes are unavailable because the data provider did not respond. Try again in a minute.");
		verify(yahoo, times(1)).quote("ASELS", true);
	}

	@Test
	void doesNotRetryTradingViewQuotesBeforeFallingBackToYahoo() {
		given(tradingView.quotes(anyList(), anyBoolean()))
				.willThrow(HttpServerErrorException.create(HttpStatus.SERVICE_UNAVAILABLE, "down", null, null, null));
		given(yahoo.quote("ASELS", true)).willReturn(Optional.of(quote("ASELS", "Yahoo Finance")));

		assertThat(service.quotes(ADA, List.of("ASELS")).quotes()).extracting(Quote::source)
				.containsExactly("Yahoo Finance");
		verify(tradingView, times(1)).quotes(anyList(), anyBoolean());
		verify(yahoo, times(1)).quote("ASELS", true);
	}

	@Test
	void retriesYahooQuoteAfterAGatewayError() {
		given(tradingView.quotes(anyList(), anyBoolean())).willReturn(List.of());
		given(yahoo.quote("NEWCO", true))
				.willThrow(HttpServerErrorException.create(HttpStatus.BAD_GATEWAY, "blip", null, null, null))
				.willReturn(Optional.of(quote("NEWCO", "Yahoo Finance")));

		assertThat(service.quotes(ADA, List.of("NEWCO")).quotes()).extracting(Quote::symbol).containsExactly("NEWCO");
		verify(yahoo, times(2)).quote("NEWCO", true);
	}

	@Test
	void tellsTheProvidersWhetherTheMarketIsOpen() {
		clock.advance(Duration.ofHours(5));
		given(tradingView.quotes(List.of("ASELS"), false)).willReturn(List.of(quote("ASELS", "TradingView")));

		assertThat(service.quotes(ADA, List.of("ASELS")).quotes()).hasSize(1);
		verify(tradingView).quotes(List.of("ASELS"), false);
	}

	@Test
	void reusesQuotesUntilTheyExpire() {
		given(tradingView.quotes(anyList(), anyBoolean())).willReturn(List.of(quote("ASELS", "TradingView")));

		service.quotes(ADA, List.of("ASELS"));
		clock.advance(Duration.ofSeconds(59));
		service.quotes(ADA, List.of("asels"));
		verify(tradingView, times(1)).quotes(anyList(), anyBoolean());

		clock.advance(Duration.ofSeconds(1));
		service.quotes(ADA, List.of("ASELS"));
		verify(tradingView, times(2)).quotes(anyList(), anyBoolean());
	}

	@Test
	void fetchesOnlyTheTickersThatAreNotCached() {
		given(tradingView.quotes(List.of("ASELS"), true)).willReturn(List.of(quote("ASELS", "TradingView")));
		given(tradingView.quotes(List.of("THYAO"), true)).willReturn(List.of(quote("THYAO", "TradingView")));

		service.quotes(ADA, List.of("ASELS"));
		Quotes quotes = service.quotes(ADA, List.of("ASELS", "THYAO"));

		assertThat(quotes.quotes()).extracting(Quote::symbol).containsExactly("ASELS", "THYAO");
		verify(tradingView).quotes(List.of("THYAO"), true);
	}

	@Test
	void remembersATickerNoProviderFound() {
		given(tradingView.quotes(anyList(), anyBoolean())).willReturn(List.of());
		given(yahoo.quote("NOPE1", true)).willReturn(Optional.empty());

		assertThat(service.quotes(ADA, List.of("NOPE1")).notFound()).containsExactly("NOPE1");
		assertThat(service.quotes(ADA, List.of("NOPE1")).notFound()).containsExactly("NOPE1");

		verify(yahoo, times(1)).quote("NOPE1", true);
		verify(tradingView, times(1)).quotes(anyList(), anyBoolean());
	}

	@Test
	void sharesOneSearchBetweenCallersThatAskTogether() throws Exception {
		CountDownLatch searching = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		given(tradingView.search("aselsan", 5)).willAnswer(invocation -> {
			searching.countDown();
			WaitingCaller.await(release);
			return List.of(new SymbolMatch("ASELS", "Aselsan", "BIST"));
		});
		ExecutorService threads = Executors.newFixedThreadPool(2);
		try {
			Future<SymbolMatches> first = threads.submit(() -> service.findSymbol(ADA, "aselsan"));
			assertThat(searching.await(5, TimeUnit.SECONDS)).isTrue();
			Future<SymbolMatches> second = WaitingCaller.start(threads, () -> service.findSymbol("cursor", "Aselsan"));

			release.countDown();

			assertThat(second.get(5, TimeUnit.SECONDS)).isEqualTo(first.get(5, TimeUnit.SECONDS));
			verify(tradingView, times(1)).search(anyString(), anyInt());
		}
		finally {
			threads.shutdownNow();
		}
	}

	@Test
	void rejectsTooFewOrTooManyTickers() {
		List<String> eleven = new ArrayList<>();
		for (int i = 0; i < 11; i++) {
			eleven.add("AB" + i);
		}

		assertThatIllegalArgumentException().isThrownBy(() -> service.quotes(ADA, List.of()))
				.withMessage("Ask for 1 to 10 tickers at a time.");
		assertThatIllegalArgumentException().isThrownBy(() -> service.quotes(ADA, null));
		assertThatIllegalArgumentException().isThrownBy(() -> service.quotes(ADA, eleven));
		assertThatIllegalArgumentException().isThrownBy(() -> service.quotes(ADA, List.of("not a ticker")))
				.withMessageContaining("findSymbol");
		verifyNoInteractions(tradingView, yahoo);
	}

	@Test
	void findsSymbolsAndCachesTheSearch() {
		given(tradingView.search("Aselsan", 5)).willReturn(List.of(new SymbolMatch("ASELS", "Aselsan", "BIST")));

		SymbolMatches matches = service.findSymbol(ADA, " Aselsan ");
		service.findSymbol(ADA, "aselsan");

		assertThat(matches).isEqualTo(new SymbolMatches("Aselsan", List.of(new SymbolMatch("ASELS", "Aselsan", "BIST"))));
		verify(tradingView, times(1)).search(anyString(), anyInt());
	}

	@Test
	void searchesACompanyName() {
		given(tradingView.search("aselsan", 5)).willReturn(List.of());
		given(tradingView.search("turk hava", 5)).willReturn(List.of());

		service.findSymbol(ADA, "aselsan");
		service.findSymbol(ADA, "turk hava");

		verify(tradingView).search("aselsan", 5);
		verify(tradingView).search("turk hava", 5);
	}

	@ParameterizedTest
	@ValueSource(strings = { "how is the wheather today ?", "how is the weather today", "ASELS!" })
	void rejectsAQuestionBeforeSearch(String query) {
		assertThatIllegalArgumentException().isThrownBy(() -> service.findSymbol(ADA, query))
				.withMessage(SymbolLookup.REJECTION);
		verifyNoInteractions(tradingView, yahoo);
	}

	@Test
	void rejectsAnotherScriptBeforeSearch() {
		assertThatIllegalArgumentException().isThrownBy(() -> service.findSymbol(ADA, "ما هو سعر ASELS؟"))
				.withMessage(QuestionLanguage.REJECTION);
		verifyNoInteractions(tradingView, yahoo);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = "   ")
	void rejectsAnEmptySearch(String query) {
		assertThatIllegalArgumentException().isThrownBy(() -> service.findSymbol(ADA, query))
				.withMessage("Give a company name or ticker of 1 to 100 characters.");
	}

	@Test
	void rejectsALongSearch() {
		assertThatIllegalArgumentException().isThrownBy(() -> service.findSymbol(ADA, "a".repeat(101)));
	}

	@Test
	void reportsSearchFailures() {
		given(tradingView.search("aselsan", 5)).willThrow(timeout("TradingView timed out"));

		assertThatIllegalStateException().isThrownBy(() -> service.findSymbol(ADA, "aselsan"))
				.withMessageStartingWith("Symbol search is unavailable");
		verify(tradingView, times(1)).search("aselsan", 5);
	}

	@Test
	void retriesSymbolSearchAfterAGatewayError() {
		given(tradingView.search("aselsan", 5))
				.willThrow(HttpServerErrorException.create(HttpStatus.SERVICE_UNAVAILABLE, "down", null, null, null))
				.willReturn(List.of(new SymbolMatch("ASELS", "Aselsan", "BIST")));

		assertThat(service.findSymbol(ADA, "aselsan").matches()).extracting(SymbolMatch::symbol).containsExactly("ASELS");
		verify(tradingView, times(2)).search("aselsan", 5);
	}

	@Test
	void retriesSymbolSearchAfterAConnectionFailure() {
		given(tradingView.search("aselsan", 5))
				.willThrow(new ResourceAccessException("refused", new ConnectException("Connection refused")))
				.willReturn(List.of(new SymbolMatch("ASELS", "Aselsan", "BIST")));

		assertThat(service.findSymbol(ADA, "aselsan").matches()).hasSize(1);
		verify(tradingView, times(2)).search("aselsan", 5);
	}

	@ParameterizedTest(name = "{0} defaults to {1}")
	@CsvSource({ "1d, 5m", "5d, 30m", "1mo, 1d", "3mo, 1d", "6mo, 1d", "1y, 1wk", "5y, 1mo" })
	void choosesTheDefaultIntervalOfTheRange(String range, String interval) {
		History history = history(range, interval);
		given(yahoo.history("ASELS", range, interval, 120)).willReturn(Optional.of(history));

		assertThat(service.history(ADA, "asels", range, null)).isSameAs(history);
		assertThat(service.history(ADA, "ASELS", range, " ")).isSameAs(history);
		verify(yahoo, times(1)).history("ASELS", range, interval, 120);
	}

	@Test
	void acceptsAnIntervalThatFitsTheRange() {
		History history = history("1y", "1d");
		given(yahoo.history("ASELS", "1y", "1d", 120)).willReturn(Optional.of(history));

		assertThat(service.history(ADA, "ASELS", "1y", " 1d ")).isSameAs(history);
	}

	@Test
	void rejectsUnsupportedRangesAndIntervals() {
		assertThatIllegalArgumentException().isThrownBy(() -> service.history(ADA, "ASELS", "2d", null))
				.withMessage("Range \"2d\" is not supported. Use one of 1d, 5d, 1mo, 3mo, 6mo, 1y, 5y.");
		assertThatIllegalArgumentException().isThrownBy(() -> service.history(ADA, "ASELS", "5y", "1m"))
				.withMessage("Interval \"1m\" does not fit range 5y. Use one of 1mo, 1wk.");
		verifyNoInteractions(yahoo);
	}

	@Test
	void reportsAnUnknownTickerAndProviderFailuresForHistory() {
		given(yahoo.history("NOPE1", "1d", "5m", 120)).willReturn(Optional.empty());
		given(yahoo.history("ASELS", "1d", "5m", 120)).willThrow(timeout("Yahoo timed out"));

		assertThatIllegalArgumentException().isThrownBy(() -> service.history(ADA, "NOPE1", "1d", null))
				.withMessageContaining("No Borsa Istanbul stock has the ticker NOPE1");
		assertThatIllegalStateException().isThrownBy(() -> service.history(ADA, "ASELS", "1d", null))
				.withMessageStartingWith("Price history is unavailable");
		verify(yahoo, times(1)).history("ASELS", "1d", "5m", 120);
	}

	@Test
	void remembersAnUnknownHistoryAndAsksAgainAfterAFailedHistory() {
		given(yahoo.history("NOPE1", "1d", "5m", 120)).willReturn(Optional.empty());
		given(yahoo.history("ASELS", "1d", "5m", 120)).willThrow(timeout("Yahoo timed out"));

		for (int i = 0; i < 2; i++) {
			assertThatIllegalArgumentException().isThrownBy(() -> service.history(ADA, "NOPE1", "1d", null))
					.withMessage("No Borsa Istanbul stock has the ticker NOPE1. Use findSymbol to look it up by company name.");
			assertThatIllegalStateException().isThrownBy(() -> service.history(ADA, "ASELS", "1d", null))
					.withMessageStartingWith("Price history is unavailable");
		}

		verify(yahoo, times(1)).history("NOPE1", "1d", "5m", 120);
		verify(yahoo, times(2)).history("ASELS", "1d", "5m", 120);
	}

	@Test
	void retriesHistoryAfterAGatewayError() {
		History history = history("5d", "1d");
		given(yahoo.history("ASELS", "5d", "1d", 120))
				.willThrow(HttpServerErrorException.create(HttpStatus.BAD_GATEWAY, "blip", null, null, null))
				.willReturn(Optional.of(history));

		assertThat(service.history(ADA, "ASELS", "5d", "1d")).isSameAs(history);
		verify(yahoo, times(2)).history("ASELS", "5d", "1d", 120);
	}

	@Test
	void retriesHistoryAfterAConnectionFailure() {
		History history = history("1d", "5m");
		given(yahoo.history("ASELS", "1d", "5m", 120))
				.willThrow(new ResourceAccessException("refused", new ConnectException("Connection refused")))
				.willReturn(Optional.of(history));

		assertThat(service.history(ADA, "ASELS", "1d", null)).isSameAs(history);
		verify(yahoo, times(2)).history("ASELS", "1d", "5m", 120);
	}

	@Test
	void spendsAProviderPermitOnlyWhenTheCacheCannotAnswer() {
		QuoteService limited = limited(1);
		given(tradingView.search("aselsan", 5)).willReturn(List.of(new SymbolMatch("ASELS", "Aselsan", "BIST")));

		limited.findSymbol(ADA, "aselsan");
		limited.findSymbol(ADA, "Aselsan");
		assertThatIllegalArgumentException().isThrownBy(() -> limited.findSymbol(ADA, "how is ASELS today"));
		assertThatIllegalArgumentException().isThrownBy(() -> limited.history(ADA, "ASELS", "2d", null));
		assertThatIllegalArgumentException().isThrownBy(() -> limited.quotes(ADA, List.of("not a ticker")));

		assertThatIllegalStateException().isThrownBy(() -> limited.findSymbol(ADA, "turk hava"))
				.withMessage(ProviderBudget.TOO_MANY);
		verify(tradingView, times(1)).search(anyString(), anyInt());
		assertThat(limited.findSymbol("cursor", "aselsan").matches()).hasSize(1);
	}

	@Test
	void spendsOnePermitForTheTradingViewBatchAndOneForEachYahooFallback() {
		QuoteService limited = limited(3);
		given(tradingView.quotes(List.of("ASELS", "NEWCO", "NEWCB"), true))
				.willReturn(List.of(quote("ASELS", "TradingView")));
		given(yahoo.quote(anyString(), anyBoolean())).willReturn(Optional.empty());

		assertThat(limited.quotes(ADA, List.of("ASELS", "NEWCO", "NEWCB")).notFound()).containsExactly("NEWCO", "NEWCB");

		assertThatIllegalStateException().isThrownBy(() -> limited.history(ADA, "ASELS", "1d", null))
				.withMessage(ProviderBudget.TOO_MANY);
		verify(yahoo, never()).history(anyString(), anyString(), anyString(), anyInt());
	}

	@Test
	void answersAnUnlistedQuoteWithoutAProviderCallOrAPermit() {
		given(tradingView.listedTickers(5000)).willReturn(new Listing(Set.of("ASELS"), 1));
		listed.refresh();
		long ceiling = budget.availableCeiling();

		Quotes quotes = service.quotes(ADA, List.of("AAPL"));

		assertThat(quotes.quotes()).isEmpty();
		assertThat(quotes.notFound()).containsExactly("AAPL");
		assertThat(budget.availableCeiling()).isEqualTo(ceiling);
		verify(tradingView, never()).quotes(anyList(), anyBoolean());
		verifyNoInteractions(yahoo);
	}

	@Test
	void fetchesOnlyTheTickersThatAreListed() {
		given(tradingView.listedTickers(5000)).willReturn(new Listing(Set.of("ASELS"), 1));
		listed.refresh();
		given(tradingView.quotes(List.of("ASELS"), true)).willReturn(List.of(quote("ASELS", "TradingView")));

		Quotes quotes = service.quotes(ADA, List.of("AAPL", "ASELS", "MSFT"));

		assertThat(quotes.quotes()).extracting(Quote::symbol).containsExactly("ASELS");
		assertThat(quotes.notFound()).containsExactly("AAPL", "MSFT");
		verify(tradingView).quotes(List.of("ASELS"), true);
		verifyNoInteractions(yahoo);
	}

	@Test
	void rejectsAnUnlistedHistoryWithTheExistingSentence() {
		given(tradingView.listedTickers(5000)).willReturn(new Listing(Set.of("ASELS"), 1));
		listed.refresh();

		assertThatIllegalArgumentException().isThrownBy(() -> service.history(ADA, "AAPL", "1d", null))
				.withMessage(NOT_LISTED);
		verify(yahoo, never()).history(anyString(), anyString(), anyString(), anyInt());
	}

	@Test
	void doesNotRememberATimedOutQuote() {
		given(tradingView.quotes(anyList(), anyBoolean())).willReturn(List.of());
		given(yahoo.quote("AAPL", true)).willThrow(timeout("Yahoo timed out"));

		assertThat(service.quotes(ADA, List.of("AAPL")).notFound()).containsExactly("AAPL");
		assertThat(service.quotes(ADA, List.of("AAPL")).notFound()).containsExactly("AAPL");

		verify(yahoo, times(2)).quote("AAPL", true);
	}

	@Test
	void doesNotRememberARefusedPermit() {
		QuoteService limited = limited(1);
		given(tradingView.quotes(List.of("ASELS"), true)).willReturn(List.of(quote("ASELS", "TradingView")));
		given(tradingView.quotes(List.of("AAPL"), true)).willReturn(List.of(quote("AAPL", "TradingView")));
		History remembered = history("1d", "5m");
		given(yahoo.history("THYAO", "1d", "5m", 120)).willReturn(Optional.of(remembered));
		limited.quotes(ADA, List.of("ASELS"));

		assertThatIllegalStateException().isThrownBy(() -> limited.quotes(ADA, List.of("AAPL")))
				.withMessage(ProviderBudget.TOO_MANY);
		assertThatIllegalStateException().isThrownBy(() -> limited.history(ADA, "THYAO", "1d", null))
				.withMessage(ProviderBudget.TOO_MANY);

		clock.advance(Duration.ofMinutes(1));
		assertThat(limited.quotes(ADA, List.of("AAPL")).quotes()).extracting(Quote::symbol).containsExactly("AAPL");
		clock.advance(Duration.ofMinutes(1));
		assertThat(limited.history(ADA, "THYAO", "1d", null)).isSameAs(remembered);
		verify(yahoo).history("THYAO", "1d", "5m", 120);
	}

	@Test
	void callsTheProvidersWhenNoListingIsLoaded() {
		given(tradingView.quotes(List.of("AAPL"), true)).willReturn(List.of());
		given(yahoo.quote("AAPL", true)).willReturn(Optional.empty());

		assertThat(service.quotes(ADA, List.of("AAPL")).notFound()).containsExactly("AAPL");

		verify(tradingView).quotes(List.of("AAPL"), true);
		verify(yahoo).quote("AAPL", true);
	}

	@Test
	void stillSearchesWhenAListingIsLoaded() {
		given(tradingView.listedTickers(5000)).willReturn(new Listing(Set.of("ASELS"), 1));
		listed.refresh();
		given(tradingView.search("aselsan", 5)).willReturn(List.of(new SymbolMatch("ASELS", "Aselsan", "BIST")));

		assertThat(service.findSymbol(ADA, "aselsan").matches()).extracting(SymbolMatch::symbol).containsExactly("ASELS");
	}

	private QuoteService limited(int permitsPerCaller) {
		StockProperties properties = ProviderBudgetTests.permits(permitsPerCaller, 60, 4);
		return new QuoteService(tradingView, yahoo, providerRetry, new ProviderBudget(clock, properties),
				new MarketClock(clock), properties, listed, notFound, clock);
	}

	private static ResourceAccessException timeout(String message) {
		return new ResourceAccessException(message, new HttpTimeoutException(message));
	}

	private static Quote quote(String symbol, String source) {
		return new Quote(symbol, symbol + " A.S.", 100.0, "TRY", 1.0, 1.01, 99.0, 101.0, 98.0, 1000L,
				OffsetDateTime.parse("2026-11-06T13:45:00+03:00"), 15, source, true);
	}

	private static History history(String range, String interval) {
		return new History("ASELS", "TRY", range, interval, List.of(), 0, null, 15, "Yahoo Finance");
	}

}
