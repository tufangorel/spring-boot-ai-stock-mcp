package org.example.stock.loadtest;

/**
 * The {@code -D} settings shared by the simulations. An unset {@code users} or {@code duration} keeps the default of
 * the simulation that is running. A live run never goes past its own default, and the distinct-keys simulation
 * refuses to run live.
 */
final class LoadSettings {

	static final int STUB_PORT = 9090;

	static final String STUB_URL = "http://127.0.0.1:" + STUB_PORT;

	private static final int LIVE_BURST_CAP = 200;

	private static final int LIVE_RATE_CAP = 20;

	private final String target;

	private final String baseUrl;

	private final int stubLatencyMillis;

	private final Integer users;

	private final Integer durationSeconds;

	private LoadSettings(String target, String baseUrl, int stubLatencyMillis, Integer users, Integer durationSeconds) {
		this.target = target;
		this.baseUrl = baseUrl;
		this.stubLatencyMillis = stubLatencyMillis;
		this.users = users;
		this.durationSeconds = durationSeconds;
	}

	static LoadSettings load() {
		String target = property("target", "stub");
		if (!target.equals("stub") && !target.equals("live")) {
			throw new IllegalArgumentException("target must be stub or live, not \"" + target + "\".");
		}
		return new LoadSettings(target, property("baseUrl", "http://127.0.0.1:8081"),
				Integer.parseInt(property("stubLatency", "200")), optional("users"), optional("duration"));
	}

	/** The distinct-keys simulation would miss the cache for every query, so it never runs against the live providers. */
	void refuseDistinctKeys() {
		if (live()) {
			throw new IllegalStateException(
					"DistinctKeys refuses target=live, because every query misses the cache and would call the providers.");
		}
	}

	/** The soak holds two callers for ten minutes, so it never runs against the live providers. */
	void refuseSoak() {
		if (live()) {
			throw new IllegalStateException("Soak refuses target=live, because the run lasts ten minutes.");
		}
	}

	boolean live() {
		return "live".equals(target);
	}

	boolean stub() {
		return !live();
	}

	String baseUrl() {
		return baseUrl;
	}

	int stubLatencyMillis() {
		return stubLatencyMillis;
	}

	/** Callers injected at the same moment. A live run stays at or below {@value #LIVE_BURST_CAP}. */
	int burstUsers() {
		return capped(users == null ? (live() ? LIVE_BURST_CAP : 5_000) : users, LIVE_BURST_CAP, "users");
	}

	/** New callers per second. A live run stays at or below {@value #LIVE_RATE_CAP}. */
	int usersPerSecond() {
		return capped(users == null ? (live() ? LIVE_RATE_CAP : 200) : users, LIVE_RATE_CAP, "users");
	}

	/** Distinct queries, stub only. */
	int distinctUsers() {
		return users == null ? 500 : users;
	}

	/** New callers per second for the soak. */
	int soakUsers() {
		return users == null ? 2 : users;
	}

	int durationSeconds() {
		return durationSeconds == null ? (live() ? 30 : 60) : durationSeconds;
	}

	/** Length of the soak. The default is ten minutes. */
	int soakDurationSeconds() {
		return durationSeconds == null ? 600 : durationSeconds;
	}

	private int capped(int chosen, int liveCap, String name) {
		if (live() && chosen > liveCap) {
			System.out.println("Capping " + name + " from " + chosen + " to " + liveCap + " because target=live.");
			return liveCap;
		}
		return chosen;
	}

	private static Integer optional(String name) {
		String value = System.getProperty(name);
		if (value == null || value.isBlank()) {
			return null;
		}
		int parsed = Integer.parseInt(value.trim());
		if (parsed < 1) {
			throw new IllegalArgumentException(name + " must be at least 1.");
		}
		return parsed;
	}

	private static String property(String name, String fallback) {
		String value = System.getProperty(name);
		return value == null || value.isBlank() ? fallback : value.trim();
	}

}
