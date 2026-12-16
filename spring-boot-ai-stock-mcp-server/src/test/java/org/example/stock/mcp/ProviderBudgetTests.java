package org.example.stock.mcp;

import java.time.Duration;
import java.time.Instant;

import io.github.bucket4j.TimeMeter;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

class ProviderBudgetTests {

	private final MutableClock clock = new MutableClock(Instant.parse("2026-11-06T11:00:00Z"));

	@Test
	void eachCallerHasItsOwnMinuteUntilTheMinutePasses() {
		ProviderBudget budget = new ProviderBudget(clock, permits(2, 60, 4));

		budget.call("ada", () -> 1);
		budget.call("ada", () -> 2);
		assertThatIllegalStateException().isThrownBy(() -> budget.call("ada", () -> 3))
				.withMessage(ProviderBudget.TOO_MANY);
		assertThat(budget.call("cursor", () -> 4)).isEqualTo(4);

		clock.advance(Duration.ofMinutes(1));

		assertThat(budget.call("ada", () -> 5)).isEqualTo(5);
	}

	@Test
	void theCeilingRefusesANewCallerAndGivesItsPermitBack() {
		ProviderBudget budget = new ProviderBudget(clock, permits(2, 3, 4));
		budget.call("ada", () -> 1);
		budget.call("ada", () -> 2);
		budget.call("bea", () -> 3);

		assertThatIllegalStateException().isThrownBy(() -> budget.call("rotated-1", () -> 4))
				.withMessage(ProviderBudget.TOO_MANY);
		assertThat(budget.availableCeiling()).isZero();
		assertThat(budget.availableInFlight()).isEqualTo(4);

		clock.advance(Duration.ofMinutes(1));

		budget.call("rotated-1", () -> 5);
		assertThat(budget.call("rotated-1", () -> 6)).isEqualTo(6);
	}

	@Test
	void anEmptyCallerBucketLeavesTheCeilingAndTheInFlightPermitAlone() {
		ProviderBudget budget = new ProviderBudget(clock, permits(1, 60, 4));
		budget.call("ada", () -> 1);

		assertThatIllegalStateException().isThrownBy(() -> budget.call("ada", () -> 2));

		assertThat(budget.availableCeiling()).isEqualTo(59);
		assertThat(budget.availableInFlight()).isEqualTo(4);
	}

	@Test
	void refusesWhenEveryInFlightPermitIsHeldAndReleasesItAfterTheCall() {
		ProviderBudget budget = new ProviderBudget(clock, permits(30, 60, 1));

		assertThatIllegalStateException()
				.isThrownBy(() -> budget.call("ada", () -> budget.call("bea", () -> 1)))
				.withMessage(ProviderBudget.IN_FLIGHT);

		assertThat(budget.availableInFlight()).isEqualTo(1);
		assertThat(budget.availableCeiling()).isEqualTo(59);
	}

	@Test
	void releasesTheInFlightPermitWhenTheProviderFails() {
		ProviderBudget budget = new ProviderBudget(clock, permits(30, 60, 1));

		assertThatIllegalStateException().isThrownBy(() -> budget.call("ada", () -> {
			throw new IllegalStateException("provider down");
		})).withMessage("provider down");

		assertThat(budget.availableInFlight()).isEqualTo(1);
	}

	@Test
	void dropsACallerThatHasNotCalledForAMinute() {
		ProviderBudget budget = new ProviderBudget(clock, permits(30, 60, 4));
		budget.call("ada", () -> 1);

		clock.advance(Duration.ofMinutes(1));
		budget.call("bea", () -> 2);

		assertThat(budget.cachedCallers()).isEqualTo(1);
	}

	@Test
	void bucketTimeIsTheApplicationClock() {
		TimeMeter meter = ProviderBudget.timeMeter(clock);

		assertThat(meter.currentTimeNanos()).isEqualTo(clock.millis() * 1_000_000L);
		assertThat(meter.isWallClockBased()).isTrue();
	}

	static StockProperties permits(int perCaller, int total, int inFlight) {
		StockProperties defaults = StockProperties.defaults();
		return new StockProperties(defaults.cacheTtl(), defaults.connectTimeout(), defaults.readTimeout(),
				defaults.tradingViewUrl(), defaults.yahooUrl(), defaults.userAgent(), defaults.yahooDelayMinutes(),
				defaults.maxSymbols(), defaults.maxMatches(), defaults.maxCandles(), defaults.recordToolPayloads(),
				defaults.maxPayloadCharacters(), perCaller, total, inFlight, defaults.cacheMaxEntries(),
				defaults.listingRefresh(), defaults.listingMaxTickers(), defaults.notFoundTtl(),
				defaults.listingRefreshEnabled());
	}

}
