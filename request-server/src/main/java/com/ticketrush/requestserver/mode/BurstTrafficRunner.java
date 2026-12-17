package com.ticketrush.requestserver.mode;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.stereotype.Component;

import com.ticketrush.requestserver.client.CentralServerClient;
import com.ticketrush.requestserver.client.CentralServerResponse;
import com.ticketrush.requestserver.config.TrafficProperties;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Component
@RequiredArgsConstructor
@Slf4j
public class BurstTrafficRunner {

	private final TrafficProperties trafficProperties;
	private final CentralServerClient centralServerClient;

	public void run() {

		int requestCount = trafficProperties.requestCount();
		long seatIdStart = trafficProperties.seatIdStart();
		int concurrency = resolveConcurrency(requestCount, trafficProperties.concurrency());

		if (requestCount <= 0) {
			log.info("BURST 모드 종료 - requestCount가 0 이하라 요청을 보내지 않습니다. requestCount={}", requestCount);
			return;
		}

		/*
		concurrency = 동시에 요청을 보내는 가상 사용자 수(스레드 수).
		- concurrency == requestCount: 모든 요청이 startLatch 해제 순간 한꺼번에 출발한다. (오픈런 재현)
		- concurrency <  requestCount: 첫 concurrency개가 동시에 출발하고,
		  나머지는 앞 요청이 끝나 스레드가 비는 대로 이어서 출발한다. (동시 접속자 수 고정 부하)
		 */
		ExecutorService executorService = Executors.newFixedThreadPool(concurrency);
		CountDownLatch startLatch = new CountDownLatch(1);
		CountDownLatch doneLatch = new CountDownLatch(requestCount);

		AtomicInteger successCount = new AtomicInteger();
		AtomicInteger failureCount = new AtomicInteger();
		LatencyRecorder latencyRecorder = new LatencyRecorder();

		log.info("BURST 모드 시작 - requestCount={}, seatIdStart={}, concurrency={}",
			requestCount, seatIdStart, concurrency);

		for (int i = 0; i < requestCount; i++) {
			final int requestIndex = i;
			executorService.submit(() -> {
				try {

					startLatch.await();

					long seatId = seatIdStart + requestIndex;
					long startedAt = System.nanoTime();

					try {
						CentralServerResponse response = centralServerClient.holdSeat(seatId);
						long elapsedMs = (System.nanoTime() - startedAt) / 1_000_000;

						successCount.incrementAndGet();
						latencyRecorder.record(elapsedMs);
						log.info("BURST 요청 성공 - requestIndex={}, seatId={}, statusCode={}, elapsedMs={}",
							requestIndex + 1, seatId, response.statusCode(), elapsedMs);
					} catch (Exception e) {
						long elapsedMs = (System.nanoTime() - startedAt) / 1_000_000;

						failureCount.incrementAndGet();
						latencyRecorder.record(elapsedMs);

						log.warn("BURST 요청 실패 - requestIndex={}, seatId={}, elapsedMs={}, message={}",
							requestIndex + 1, seatId, elapsedMs, e.getMessage());
					}
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					throw new IllegalStateException("BURST 요청 대기 중 인터럽트가 발생했습니다.", e);
				} finally {
					doneLatch.countDown();
				}
			});
		}

		long startedAt = System.nanoTime();
		try {
			startLatch.countDown();
			awaitDone(doneLatch);
		} finally {
			executorService.shutdown();
		}
		long durationMs = TrafficThroughput.elapsedMs(startedAt);

		LatencyRecorder.Summary latency = latencyRecorder.summarize();

		log.info(
			"BURST 모드 종료 - requestCount={}, successCount={}, failureCount={}, durationMs={}, tps={}, "
				+ "averageElapsedMs={}, maxElapsedMs={}, p50Ms={}, p95Ms={}, p99Ms={}",
			requestCount,
			successCount.get(),
			failureCount.get(),
			durationMs,
			TrafficThroughput.tps(requestCount, durationMs),
			latency.averageMs(),
			latency.maxMs(),
			latency.p50Ms(),
			latency.p95Ms(),
			latency.p99Ms()
		);
	}

	/*
	concurrency 미설정(0) 또는 음수면 requestCount만큼 한꺼번에 보낸다.
	requestCount보다 크게 잡아도 놀고 있는 스레드만 늘어나므로 requestCount로 제한한다.
	 */
	private int resolveConcurrency(int requestCount, int configuredConcurrency) {
		int upperBound = Math.max(requestCount, 1);

		if (configuredConcurrency <= 0) {
			return upperBound;
		}

		return Math.min(configuredConcurrency, upperBound);
	}

	private void awaitDone(CountDownLatch doneLatch) {
		try {
			doneLatch.await();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("BURST 요청 종료 대기 중 인터럽트가 발생했습니다.", e);
		}
	}

}
