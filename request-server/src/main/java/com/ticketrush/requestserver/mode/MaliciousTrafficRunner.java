package com.ticketrush.requestserver.mode;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketrush.requestserver.client.CentralServerClient;
import com.ticketrush.requestserver.client.CentralServerResponse;
import com.ticketrush.requestserver.config.TrafficProperties;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/*
MALICIOUS 모드: 같은 좌석(seat-id-start) 하나에 requestCount개의 요청을 동시에 보낸다.

좌석이 AVAILABLE 상태에서 시작했다면 기대 결과는
- successCount  = 1  (단 한 명만 점유 성공)
- rejectedCount = requestCount - 1  (SEAT_CANNOT_BE_HELD로 정상 거절)
- failureCount  = 0  (타임아웃, 5xx 등 진짜 오류)

successCount가 2 이상이면 중복 점유가 발생한 것이므로 동시성 제어가 깨진 것이다.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class MaliciousTrafficRunner {

	private static final String SEAT_CANNOT_BE_HELD = "SEAT_CANNOT_BE_HELD";

	private final TrafficProperties trafficProperties;
	private final CentralServerClient centralServerClient;
	private final ObjectMapper objectMapper;

	public void run() {

		int requestCount = trafficProperties.requestCount();
		long targetSeatId = trafficProperties.seatIdStart();
		int concurrency = resolveConcurrency(requestCount, trafficProperties.concurrency());

		if (requestCount <= 0) {
			log.info("MALICIOUS 모드 종료 - requestCount가 0 이하라 요청을 보내지 않습니다. requestCount={}", requestCount);
			return;
		}

		ExecutorService executorService = Executors.newFixedThreadPool(concurrency);
		CountDownLatch startLatch = new CountDownLatch(1);
		CountDownLatch doneLatch = new CountDownLatch(requestCount);

		AtomicInteger successCount = new AtomicInteger();
		AtomicInteger rejectedCount = new AtomicInteger();
		AtomicInteger failureCount = new AtomicInteger();
		LatencyRecorder latencyRecorder = new LatencyRecorder();

		log.info("MALICIOUS 모드 시작 - requestCount={}, targetSeatId={}, concurrency={}",
			requestCount, targetSeatId, concurrency);

		for (int i = 0; i < requestCount; i++) {
			final int requestIndex = i;
			executorService.submit(() -> {
				try {
					startLatch.await();

					long startedAt = System.nanoTime();

					try {
						CentralServerResponse response = centralServerClient.holdSeat(targetSeatId);
						long elapsedMs = recordElapsed(startedAt, latencyRecorder);

						successCount.incrementAndGet();
						log.info("MALICIOUS 점유 성공 - requestIndex={}, seatId={}, statusCode={}, elapsedMs={}",
							requestIndex + 1, targetSeatId, response.statusCode(), elapsedMs);
					} catch (WebClientResponseException e) {
						long elapsedMs = recordElapsed(startedAt, latencyRecorder);

						if (isHoldRejected(e)) {
							rejectedCount.incrementAndGet();
							log.debug("MALICIOUS 점유 거절 - requestIndex={}, seatId={}, statusCode={}, elapsedMs={}",
								requestIndex + 1, targetSeatId, e.getStatusCode().value(), elapsedMs);
							return;
						}

						failureCount.incrementAndGet();
						log.warn("MALICIOUS 요청 실패 - requestIndex={}, seatId={}, statusCode={}, elapsedMs={}, body={}",
							requestIndex + 1, targetSeatId, e.getStatusCode().value(), elapsedMs,
							e.getResponseBodyAsString());
					} catch (Exception e) {
						long elapsedMs = recordElapsed(startedAt, latencyRecorder);

						failureCount.incrementAndGet();
						log.warn("MALICIOUS 요청 실패 - requestIndex={}, seatId={}, elapsedMs={}, message={}",
							requestIndex + 1, targetSeatId, elapsedMs, e.getMessage());
					}
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					throw new IllegalStateException("MALICIOUS 요청 대기 중 인터럽트가 발생했습니다.", e);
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
			"MALICIOUS 모드 종료 - requestCount={}, targetSeatId={}, successCount={}, rejectedCount={}, failureCount={}, "
				+ "durationMs={}, tps={}, averageElapsedMs={}, maxElapsedMs={}, p50Ms={}, p95Ms={}, p99Ms={}",
			requestCount,
			targetSeatId,
			successCount.get(),
			rejectedCount.get(),
			failureCount.get(),
			durationMs,
			TrafficThroughput.tps(requestCount, durationMs),
			latency.averageMs(),
			latency.maxMs(),
			latency.p50Ms(),
			latency.p95Ms(),
			latency.p99Ms()
		);

		if (successCount.get() > 1) {
			log.error("MALICIOUS 검증 실패 - 같은 좌석이 {}번 점유되었습니다. 동시성 제어를 확인하세요. seatId={}",
				successCount.get(), targetSeatId);
		} else if (successCount.get() == 0) {
			log.warn("MALICIOUS 점유 성공 0건 - 좌석이 이미 HELD/CONFIRMED 상태였거나 오류로 모두 실패했습니다. seatId={}",
				targetSeatId);
		}
	}

	/*
	중앙 서버는 점유 불가 좌석에 400 + error.code=SEAT_CANNOT_BE_HELD를 돌려준다.
	상태코드만 보면 잘못된 요청(400 VALIDATION_ERROR)과 구분할 수 없으므로 error.code로 판단한다.
	 */
	private boolean isHoldRejected(WebClientResponseException e) {
		try {
			JsonNode body = objectMapper.readTree(e.getResponseBodyAsString());
			return SEAT_CANNOT_BE_HELD.equals(body.path("error").path("code").asText());
		} catch (Exception parseException) {
			return false;
		}
	}

	private long recordElapsed(long startedAt, LatencyRecorder latencyRecorder) {
		long elapsedMs = TrafficThroughput.elapsedMs(startedAt);
		latencyRecorder.record(elapsedMs);
		return elapsedMs;
	}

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
			throw new IllegalStateException("MALICIOUS 요청 종료 대기 중 인터럽트가 발생했습니다.", e);
		}
	}

}
