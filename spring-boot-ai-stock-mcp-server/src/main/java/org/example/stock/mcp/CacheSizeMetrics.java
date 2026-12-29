package org.example.stock.mcp;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * Publishes the estimated size of the quote cache, the not-found memory, and the caller-budget map on the metrics
 * endpoint the server already exposes. A soak can then see whether those Caffeine caches stay inside their caps.
 */
@Component
class CacheSizeMetrics {

	static final String QUOTES = "stocks.cache.quotes";

	static final String NOT_FOUND = "stocks.cache.notfound";

	static final String CALLERS = "stocks.budget.callers";

	CacheSizeMetrics(MeterRegistry meters, QuoteService quotes, NotFoundTickers notFound, ProviderBudget budget) {
		Gauge.builder(QUOTES, quotes, QuoteService::quoteCacheSize)
				.description("Estimated entries in the quote cache")
				.register(meters);
		Gauge.builder(NOT_FOUND, notFound, NotFoundTickers::size)
				.description("Estimated entries in the not-found memory")
				.register(meters);
		Gauge.builder(CALLERS, budget, ProviderBudget::cachedCallers)
				.description("Callers currently held in the provider budget")
				.register(meters);
	}

}
