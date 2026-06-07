package com.ticketrush.requestserver.mode;

import org.springframework.stereotype.Component;

import com.ticketrush.requestserver.client.CentralServerClient;
import com.ticketrush.requestserver.client.CentralServerResponse;
import com.ticketrush.requestserver.config.TrafficProperties;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Component
@RequiredArgsConstructor
@Slf4j
public class NormalTrafficRunner {

	private final TrafficProperties trafficProperties;
	private final CentralServerClient centralServerClient;

	public void run() {
		int requestCount = trafficProperties.requestCount();
		long seatIdStart = trafficProperties.seatIdStart();
		long intervalMs = trafficProperties.intervalMs();

		log.info("NORMAL 모드 시작 - requestCount={}, seatIdStart={}, intervalMs={}",
			requestCount, seatIdStart, intervalMs);

		for (int i = 0; i < requestCount; i++) {
			long seatId = seatIdStart + i;
			long startedAt = System.nanoTime();

			try {
				CentralServerResponse response = centralServerClient.holdSeat(seatId);
				long elapsedMs = (System.nanoTime() - startedAt) / 1_000_000;
				log.info("NORMAL 요청 성공 - requestIndex={}, seatId={}, statusCode={}, elapsedMs={}",
					i + 1, seatId, response.statusCode(), elapsedMs);
			} catch (Exception e) {
				long elapsedMs = (System.nanoTime() - startedAt) / 1_000_000;
				log.warn("NORMAL 요청 실패 - requestIndex={}, seatId={}, elapsedMs={}, message={}",
					i + 1, seatId, elapsedMs, e.getMessage());
			}

			sleep(intervalMs);
		}

		log.info("NORMAL 모드 종료 - requestCount={}", requestCount);
	}

	private void sleep(long intervalMs) {
		try {
			Thread.sleep(intervalMs);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("요청 대기 중 인터럽트가 발생했습니다.", e);
		}
	}

}
