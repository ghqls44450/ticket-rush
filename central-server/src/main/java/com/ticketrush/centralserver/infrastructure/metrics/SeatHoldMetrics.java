package com.ticketrush.centralserver.infrastructure.metrics;

import org.springframework.stereotype.Component;

import com.ticketrush.centralserver.infrastructure.config.seat.SeatHoldProperties;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

/*
좌석 점유 시도 결과와 락 충돌을 Prometheus 지표로 남긴다.
노출 이름:
- seat_hold_attempts_total{strategy, result="success|rejected|not_found"}
- seat_hold_lock_conflicts_total{strategy}

HTTP 상태코드만으로는 "이미 점유된 좌석이라 거절"과 "잘못된 요청"이 모두 400이라 구분되지 않으므로,
비즈니스 결과 기준의 counter를 따로 둔다.
strategy 태그에는 실행 중인 락 전략이 붙어, 전략을 바꿔 실험한 결과를 같은 대시보드에서 나눠 본다.

락 충돌은 전략이 경쟁에서 진 횟수다.
- OPTIMISTIC: version이 달라 UPDATE가 0건이 된 횟수 (재시도마다 1)
- REDIS_LOCK: 락을 얻지 못한 횟수
CONDITIONAL_UPDATE와 PESSIMISTIC은 DB가 줄을 세워 처리하므로 충돌로 세지 않는다.

counter는 생성 시점에 미리 등록해 요청이 없어도 0으로 노출되게 한다. (Grafana에서 No data 방지)
 */
@Component
public class SeatHoldMetrics {

	private static final String ATTEMPTS_METRIC = "seat.hold.attempts";
	private static final String ATTEMPTS_DESCRIPTION = "좌석 점유 시도 결과";
	private static final String CONFLICTS_METRIC = "seat.hold.lock.conflicts";
	private static final String CONFLICTS_DESCRIPTION = "좌석 점유 락 충돌 횟수";

	private final Counter success;
	private final Counter rejected;
	private final Counter notFound;
	private final Counter lockConflicts;

	public SeatHoldMetrics(MeterRegistry meterRegistry, SeatHoldProperties seatHoldProperties) {
		String strategy = seatHoldProperties.lockStrategy().name();
		this.success = attempts(meterRegistry, strategy, "success");
		this.rejected = attempts(meterRegistry, strategy, "rejected");
		this.notFound = attempts(meterRegistry, strategy, "not_found");
		this.lockConflicts = Counter.builder(CONFLICTS_METRIC)
			.description(CONFLICTS_DESCRIPTION)
			.tag("strategy", strategy)
			.register(meterRegistry);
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

	public void recordLockConflict() {
		lockConflicts.increment();
	}

	private Counter attempts(MeterRegistry meterRegistry, String strategy, String result) {
		return Counter.builder(ATTEMPTS_METRIC)
			.description(ATTEMPTS_DESCRIPTION)
			.tag("strategy", strategy)
			.tag("result", result)
			.register(meterRegistry);
	}
}
