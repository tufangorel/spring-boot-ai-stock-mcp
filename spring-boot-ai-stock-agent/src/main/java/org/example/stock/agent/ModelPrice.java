package org.example.stock.agent;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** List price of one model in US dollars per million input and output tokens. */
public record ModelPrice(BigDecimal inputPerMillion, BigDecimal outputPerMillion) {

	private static final BigDecimal MILLION = new BigDecimal("1000000");

	/** The cost of one call, or null when the input or the output price is not set. */
	BigDecimal cost(int input, int output) {
		if (inputPerMillion == null || outputPerMillion == null) {
			return null;
		}
		return inputPerMillion.multiply(BigDecimal.valueOf(input))
				.add(outputPerMillion.multiply(BigDecimal.valueOf(output)))
				.divide(MILLION, 6, RoundingMode.HALF_UP);
	}

}
