package com.ticketrush.requestserver.mode;

import java.util.Locale;

/*
모드 전체 소요 시간과 초당 처리량(TPS) 계산.
소요 시간은 모든 스레드가 동시에 출발한 순간(startLatch 해제)부터 마지막 응답까지라, JVM 기동 시간은 들어가지 않는다.
 */
public final class TrafficThroughput {

	private TrafficThroughput() {
	}

	public static long elapsedMs(long startedAtNanos) {
		return (System.nanoTime() - startedAtNanos) / 1_000_000;
	}

	public static String tps(int requestCount, long durationMs) {
		if (durationMs <= 0) {
			return "0.0";
		}
		return String.format(Locale.ROOT, "%.1f", requestCount * 1000.0 / durationMs);
	}
}
