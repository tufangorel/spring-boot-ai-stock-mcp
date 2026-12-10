package org.example.stock.agent;

import java.math.BigDecimal;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Model list prices keyed by model id, such as {@code stocks.model-prices[gpt-6.1-sol]}. */
@ConfigurationProperties("stocks")
public record ModelPriceProperties(@DefaultValue Map<String, ModelPrice> modelPrices) {

	/** Estimated cost of one call, or null when that model id has no price or only half of one. */
	BigDecimal cost(String modelId, int input, int output) {
		ModelPrice price = modelPrices.get(modelId);
		return price == null ? null : price.cost(input, output);
	}

}
