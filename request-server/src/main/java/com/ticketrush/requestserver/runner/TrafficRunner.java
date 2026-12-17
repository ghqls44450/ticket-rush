package com.ticketrush.requestserver.runner;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import com.ticketrush.requestserver.client.CentralServerClient;
import com.ticketrush.requestserver.config.TrafficProperties;
import com.ticketrush.requestserver.mode.BurstTrafficRunner;
import com.ticketrush.requestserver.mode.MaliciousTrafficRunner;
import com.ticketrush.requestserver.mode.NormalTrafficRunner;
import com.ticketrush.requestserver.mode.TrafficMode;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Component
@RequiredArgsConstructor
public class TrafficRunner implements ApplicationRunner {

	private final TrafficProperties trafficProperties;
	private final NormalTrafficRunner normalTrafficRunner;
	private final BurstTrafficRunner burstTrafficRunner;
	private final MaliciousTrafficRunner maliciousTrafficRunner;
	private final CentralServerClient centralServerClient;

	@Override
	public void run(ApplicationArguments args) throws Exception {
		if (trafficProperties.mode() == TrafficMode.NORMAL) {
			normalTrafficRunner.run();
			return;
		} else if (trafficProperties.mode() == TrafficMode.BURST) {
			warmUpConnections();
			burstTrafficRunner.run();
			return;
		} else if (trafficProperties.mode() == TrafficMode.MALICIOUS) {
			warmUpConnections();
			maliciousTrafficRunner.run();
			return;
		}

		throw new IllegalArgumentException("지원하지 않는 모드입니다.");
	}

	/*
	동시에 출발하는 요청 수만큼 커넥션을 미리 연다. 응답 시간에 클라이언트 기동 비용이 섞이지 않게 한다.
	 */
	private void warmUpConnections() {
		int requestCount = Math.max(trafficProperties.requestCount(), 1);
		int concurrency = trafficProperties.concurrency() <= 0
			? requestCount
			: Math.min(trafficProperties.concurrency(), requestCount);

		long startedAt = System.nanoTime();
		centralServerClient.warmUp(concurrency);
		log.info("커넥션 워밍업 완료 - connections={}, elapsedMs={}", concurrency, (System.nanoTime() - startedAt) / 1_000_000);
	}
}
