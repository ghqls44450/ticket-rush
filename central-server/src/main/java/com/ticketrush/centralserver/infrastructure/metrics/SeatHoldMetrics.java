package com.ticketrush.centralserver.infrastructure.metrics;

import org.springframework.stereotype.Component;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

/*
좌석 점유 시도 결과를 Prometheus 지표로 남긴다.
노출 이름: seat_hold_attempts_total{result="success|rejected|not_found"}

HTTP 상태코드만으로는 "이미 점유된 좌석이라 거절"과 "잘못된 요청"이 모두 400이라 구분되지 않으므로,
비즈니스 결과 기준의 counter를 따로 둔다.
counter는 생성 시점에 미리 등록해 요청이 없어도 0으로 노출되게 한다. (Grafana에서 No data 방지)
 */
@Component
public class SeatHoldMetrics {

	private static final String METRIC_NAME = "seat.hold.attempts";
	private static final String DESCRIPTION = "좌석 점유 시도 결과";

	private final Counter success;
	private final Counter rejected;
	private final Counter notFound;

	public SeatHoldMetrics(MeterRegistry meterRegistry) {
		this.success = counter(meterRegistry, "success");
		this.rejected = counter(meterRegistry, "rejected");
		this.notFound = counter(meterRegistry, "not_found");
	}

	public void recordSuccess() {
		success.increment();
	}

	public void recordRejected() {
		rejected.increment();
	}

	public void recordNotFound() {
		notFound.increment();
	}

	private Counter counter(MeterRegistry meterRegistry, String result) {
		return Counter.builder(METRIC_NAME)
			.description(DESCRIPTION)
			.tag("result", result)
			.register(meterRegistry);
	}
}
