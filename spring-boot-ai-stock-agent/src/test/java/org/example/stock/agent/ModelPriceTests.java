package org.example.stock.agent;

import java.math.BigDecimal;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ModelPriceTests {

	private static final ModelPrice PRICE = new ModelPrice(new BigDecimal("2"), new BigDecimal("10"));

	@Test
	void pricesInputAndOutputTokensPerMillion() {
		assertThat(PRICE.cost(840, 40)).isEqualByComparingTo("0.002080");
		assertThat(PRICE.cost(1_000_000, 1_000_000)).isEqualByComparingTo("12");
	}

	@Test
	void roundsToSixDecimalsHalfUp() {
		assertThat(PRICE.cost(1, 0).toPlainString()).isEqualTo("0.000002");
		assertThat(new ModelPrice(new BigDecimal("0.5"), BigDecimal.ZERO).cost(1, 0).toPlainString())
				.isEqualTo("0.000001");
	}

	@Test
	void hasNoCostWhenTheInputOrTheOutputPriceIsMissing() {
		assertThat(new ModelPrice(new BigDecimal("2"), null).cost(840, 40)).isNull();
		assertThat(new ModelPrice(null, new BigDecimal("10")).cost(840, 40)).isNull();
	}

	@Test
	void looksUpThePriceByModelId() {
		ModelPriceProperties prices = new ModelPriceProperties(Map.of("gpt-6.1-sol", PRICE));

		assertThat(prices.cost("gpt-6.1-sol", 840, 40)).isEqualByComparingTo("0.002080");
		assertThat(prices.cost("gpt-4o-mini", 840, 40)).isNull();
	}

}
