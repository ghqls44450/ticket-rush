package com.ticketrush.requestserver.mode;

import java.util.Arrays;
import java.util.concurrent.ConcurrentLinkedQueue;

/*
요청별 왕복 시간을 모아 평균, 최댓값, 백분위수(P50/P95/P99)를 계산한다.
여러 스레드가 동시에 record를 호출하므로 thread-safe한 큐에 담는다.

Prometheus 히스토그램은 bucket 경계로 근사하지만, 여기서는 모든 값을 정렬해 정확한 값을 구한다.
백분위수는 nearest-rank 방식: 정렬한 n개 중 ceil(p/100 * n)번째 값.
 */
public class LatencyRecorder {

	private final ConcurrentLinkedQueue<Long> elapsedMillis = new ConcurrentLinkedQueue<>();

	public void record(long elapsedMs) {
		elapsedMillis.add(elapsedMs);
	}

	public Summary summarize() {
		long[] sorted = elapsedMillis.stream().mapToLong(Long::longValue).sorted().toArray();

		if (sorted.length == 0) {
			return new Summary(0, 0, 0, 0, 0);
		}

		return new Summary(
			Arrays.stream(sorted).sum() / sorted.length,
			sorted[sorted.length - 1],
			percentile(sorted, 50),
			percentile(sorted, 95),
			percentile(sorted, 99)
		);
	}

	private static long percentile(long[] sorted, int percent) {
		int rank = (int)Math.ceil(percent / 100.0 * sorted.length);
		return sorted[Math.max(rank, 1) - 1];
	}

	public record Summary(long averageMs, long maxMs, long p50Ms, long p95Ms, long p99Ms) {
	}
}
