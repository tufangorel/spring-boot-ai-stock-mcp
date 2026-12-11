package org.example.stock.mcp;

import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Starts a caller on another thread and returns once that thread is parked, waiting for a load another caller runs. */
final class WaitingCaller {

	private WaitingCaller() {
	}

	static <T> Future<T> start(ExecutorService threads, Callable<T> task) throws InterruptedException {
		AtomicReference<Thread> worker = new AtomicReference<>();
		Future<T> future = threads.submit(() -> {
			worker.set(Thread.currentThread());
			return task.call();
		});
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		while (worker.get() == null || worker.get().getState() != Thread.State.WAITING) {
			if (System.nanoTime() > deadline) {
				throw new AssertionError("the caller did not wait for the load");
			}
			Thread.sleep(1);
		}
		return future;
	}

	/** Blocks a load until the test opens {@code latch}. */
	static void await(CountDownLatch latch) {
		try {
			if (!latch.await(5, TimeUnit.SECONDS)) {
				throw new AssertionError("the test did not release the load");
			}
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(ex);
		}
	}

	/** What the caller failed with. */
	static Throwable failure(Future<?> future) {
		try {
			future.get(5, TimeUnit.SECONDS);
		}
		catch (Exception ex) {
			return ex.getCause();
		}
		throw new AssertionError("expected the caller to fail");
	}

}
