package com.gateway.payment;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** Sends requests at the same moment, each from its own thread, so they race for the same payment row. */
final class AllAtOnce {

	private AllAtOnce() {
	}

	/** The HTTP status of each request, in the order given. A request stuck for 30 s fails the test instead of hanging it. */
	static List<Integer> statuses(List<Callable<MvcTestResult>> requests) throws Exception {
		CountDownLatch start = new CountDownLatch(1);
		List<Future<MvcTestResult>> results = new ArrayList<>();

		try (ExecutorService threads = Executors.newFixedThreadPool(requests.size())) {
			for (Callable<MvcTestResult> request : requests) {

				results.add(threads.submit(() -> {
					start.await();
					return request.call();
				}));

			}
			start.countDown();

			List<Integer> statuses = new ArrayList<>();
			for (Future<MvcTestResult> result : results) {
				statuses.add(result.get(30, TimeUnit.SECONDS).getResponse().getStatus());
			}
			return statuses;
		}
	}
}
