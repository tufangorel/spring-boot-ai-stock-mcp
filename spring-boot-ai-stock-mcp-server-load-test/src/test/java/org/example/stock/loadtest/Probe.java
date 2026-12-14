package org.example.stock.loadtest;

import java.io.IOException;
import java.io.UncheckedIOException;

/** Starts the stub when this run uses one, and prints how many requests reached a provider. */
final class Probe {

	private final LoadSettings settings;

	private final StubProvider stub;

	private final ProviderRequests providers;

	Probe(LoadSettings settings) {
		this.settings = settings;
		this.stub = new StubProvider(settings.stubLatencyMillis());
		this.providers = new ProviderRequests(settings.baseUrl());
	}

	void start() {
		try {
			if (settings.stub()) {
				stub.start();
			}
			providers.mark();
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	/** Provider requests added during the run. Stops the stub afterwards. */
	long finish(String description) {
		long added = providers.added();
		String stubCount = settings.stub() ? ", and the stub received " + stub.requests() : "";
		System.out.println(description + ": " + added + " request(s) left the server for a provider" + stubCount + ".");
		if (settings.stub()) {
			stub.stop();
		}
		return added;
	}

}
