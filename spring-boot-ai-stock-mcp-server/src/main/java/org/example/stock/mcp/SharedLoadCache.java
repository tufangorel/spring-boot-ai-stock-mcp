package org.example.stock.mcp;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;
import java.util.function.Supplier;

import com.github.benmanes.caffeine.cache.AsyncCache;
import com.github.benmanes.caffeine.cache.Caffeine;

/**
 * An in-memory cache whose entries expire after the configured time and whose size is capped. A miss is loaded once:
 * the first caller runs the load on its own thread, and callers that ask for the same key meanwhile wait for that
 * load. A load that fails or finds nothing is not kept, so the next call tries again. The application {@link Clock}
 * drives the expiry.
 */
final class SharedLoadCache<K, V> {

	private final AsyncCache<K, V> cache;

	SharedLoadCache(Clock clock, Duration ttl, int maxEntries) {
		this.cache = Caffeine.newBuilder()
				.expireAfterWrite(ttl)
				.maximumSize(maxEntries)
				.ticker(() -> clock.millis() * 1_000_000L)
				.executor(Runnable::run)
				.buildAsync();
	}

	/** The cached value, the result of a load already in progress, or the result of {@code loader} run here. */
	V get(K key, Supplier<V> loader) {
		CompletableFuture<V> own = new CompletableFuture<>();
		CompletableFuture<V> existing = cache.asMap().putIfAbsent(key, own);
		if (existing != null) {
			return join(existing);
		}
		try {
			V value = loader.get();
			own.complete(value);
			return value;
		}
		catch (RuntimeException | Error ex) {
			own.completeExceptionally(ex);
			throw ex;
		}
	}

	/**
	 * The values for {@code keys} that are cached or could be loaded, in the order of {@code keys}. The keys no other
	 * caller is loading go to one {@code bulkLoader} call; the others wait for their load. A key the loader does not
	 * return is left out.
	 */
	Map<K, V> getAll(Collection<K> keys, Function<List<K>, Map<K, V>> bulkLoader) {
		ConcurrentMap<K, CompletableFuture<V>> entries = cache.asMap();
		Map<K, CompletableFuture<V>> own = new LinkedHashMap<>();
		Map<K, CompletableFuture<V>> others = new LinkedHashMap<>();
		for (K key : keys) {
			CompletableFuture<V> future = new CompletableFuture<>();
			CompletableFuture<V> existing = entries.putIfAbsent(key, future);
			if (existing == null) {
				own.put(key, future);
			}
			else {
				others.put(key, existing);
			}
		}
		Map<K, V> loaded = own.isEmpty() ? Map.of() : load(own, bulkLoader);
		Map<K, V> values = new LinkedHashMap<>();
		for (K key : keys) {
			V value = own.containsKey(key) ? loaded.get(key) : join(others.get(key));
			if (value != null) {
				values.put(key, value);
			}
		}
		return values;
	}

	/** Entries kept after expired and evicted ones are removed. */
	long size() {
		cache.synchronous().cleanUp();
		return cache.synchronous().estimatedSize();
	}

	private Map<K, V> load(Map<K, CompletableFuture<V>> own, Function<List<K>, Map<K, V>> bulkLoader) {
		Map<K, V> loaded;
		try {
			loaded = bulkLoader.apply(new ArrayList<>(own.keySet()));
		}
		catch (RuntimeException | Error ex) {
			own.values().forEach(future -> future.completeExceptionally(ex));
			throw ex;
		}
		own.forEach((key, future) -> future.complete(loaded.get(key)));
		return loaded;
	}

	/** A load only fails with the {@link RuntimeException} or {@link Error} its loader threw, which is rethrown here. */
	private static <V> V join(CompletableFuture<V> future) {
		try {
			return future.join();
		}
		catch (CompletionException ex) {
			if (ex.getCause() instanceof Error error) {
				throw error;
			}
			throw (RuntimeException) ex.getCause();
		}
	}

}
