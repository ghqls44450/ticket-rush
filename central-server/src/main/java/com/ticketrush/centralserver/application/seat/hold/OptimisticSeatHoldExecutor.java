package com.ticketrush.centralserver.application.seat.hold;

import java.util.Optional;

import org.springframework.stereotype.Component;

import com.ticketrush.centralserver.domain.seat.SeatHoldLockStrategy;
import com.ticketrush.centralserver.domain.seat.SeatStatus;
import com.ticketrush.centralserver.infrastructure.config.seat.SeatHoldProperties;
import com.ticketrush.centralserver.infrastructure.metrics.SeatHoldMetrics;
import com.ticketrush.centralserver.infrastructure.persistence.mapper.SeatQueryMapper;
import com.ticketrush.centralserver.infrastructure.persistence.model.SeatVersionRow;

import lombok.RequiredArgsConstructor;

/*
잠금 없이 상태와 version을 읽고, UPDATE ... WHERE version = 읽은값 으로 바꾼다.
그사이 다른 요청이 행을 바꿨으면 version이 올라가 있어 0건이 되고(충돌), 다시 읽어 재시도한다.
재시도에서 HELD를 읽으면 거절, 재시도 횟수를 다 쓰면 거절한다.

의도적으로 트랜잭션을 걸지 않는다.
MySQL 기본 격리 수준(REPEATABLE READ)에서 한 트랜잭션 안의 재조회는 첫 조회와 같은 스냅샷을 보므로,
재시도해도 계속 예전 version을 읽어 매번 충돌한다. 각 조회와 UPDATE를 autocommit으로 실행해 최신 값을 읽는다.
 */
@RequiredArgsConstructor
@Component
public class OptimisticSeatHoldExecutor implements SeatHoldExecutor {

	private final SeatQueryMapper seatQueryMapper;
	private final SeatHoldProperties seatHoldProperties;
	private final SeatHoldMetrics seatHoldMetrics;

	@Override
	public SeatHoldLockStrategy strategy() {
		return SeatHoldLockStrategy.OPTIMISTIC;
	}

	@Override
	public SeatHoldResult hold(Long seatId) {

		int maxAttempts = seatHoldProperties.optimisticMaxRetries() + 1;

		for (int attempt = 1; attempt <= maxAttempts; attempt++) {

			Optional<SeatVersionRow> seat = seatQueryMapper.findVersionById(seatId);
			if (seat.isEmpty()) {
				return SeatHoldResult.NOT_FOUND;
			}

			if (!SeatStatus.from(seat.get().status()).canTransitionTo(SeatStatus.HELD)) {
				return SeatHoldResult.REJECTED;
			}

			if (seatQueryMapper.holdSeatIfVersionMatches(seatId, seat.get().version()) == 1) {
				return SeatHoldResult.HELD;
			}

			seatHoldMetrics.recordLockConflict();
		}

		return SeatHoldResult.REJECTED;
	}
}
