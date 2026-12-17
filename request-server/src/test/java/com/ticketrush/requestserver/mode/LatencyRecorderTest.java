package com.ticketrush.requestserver.mode;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LatencyRecorderTest {

	@Test
	@DisplayName("1~100ms를 기록하면 평균 50, 최댓값 100, P50/P95/P99는 50/95/99")
	void 백분위수_계산() {
		LatencyRecorder recorder = new LatencyRecorder();
		for (long elapsedMs = 100; elapsedMs >= 1; elapsedMs--) {
			recorder.record(elapsedMs);
		}

		LatencyRecorder.Summary summary = recorder.summarize();

		assertEquals(50, summary.averageMs());
		assertEquals(100, summary.maxMs());
		assertEquals(50, summary.p50Ms());
		assertEquals(95, summary.p95Ms());
		assertEquals(99, summary.p99Ms());
	}

	@Test
	@DisplayName("값이 하나면 모든 지표가 그 값")
	void 값이_하나() {
		LatencyRecorder recorder = new LatencyRecorder();
		recorder.record(7);

		assertEquals(new LatencyRecorder.Summary(7, 7, 7, 7, 7), recorder.summarize());
	}

	@Test
	@DisplayName("기록이 없으면 0")
	void 기록이_없으면_0() {
		assertEquals(new LatencyRecorder.Summary(0, 0, 0, 0, 0), new LatencyRecorder().summarize());
	}
}
