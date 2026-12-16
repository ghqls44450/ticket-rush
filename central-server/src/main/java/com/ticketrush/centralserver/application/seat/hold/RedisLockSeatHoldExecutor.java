package com.ticketrush.centralserver.application.seat.hold;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;

import com.ticketrush.centralserver.domain.seat.SeatHoldLockStrategy;
import com.ticketrush.centralserver.domain.seat.SeatStatus;
import com.ticketrush.centralserver.infrastructure.cache.SeatLockRepository;
import com.ticketrush.centralserver.infrastructure.config.seat.SeatHoldProperties;
import com.ticketrush.centralserver.infrastructure.metrics.SeatHoldMetrics;
import com.ticketrush.centralserver.infrastructure.persistence.mapper.SeatQueryMapper;
import com.ticketrush.centralserver.infrastructure.persistence.model.SeatRow;

import lombok.RequiredArgsConstructor;

/*
Redis 좌석 락을 얻은 요청만 DB에서 상태를 검사하고 바꾼다. 락을 못 얻으면 기다리지 않고 거절한다.

순서: 락 획득 -> 트랜잭션 시작 -> 검사, UPDATE -> 커밋 -> 락 해제
트랜잭션을 락 안쪽에 두는 이유: 커밋 전에 락을 풀면, 다음 요청이 아직 커밋되지 않은 AVAILABLE을 읽고 중복 점유할 수 있다.

DB에는 잠금도 상태 조건도 두지 않아, 중복 점유를 막는 것은 Redis 락뿐이다. (전략 비교를 위해 의도적으로 분리)
AVAILABLE -> HELD로 바꾸는 경로는 점유 API뿐이라 이 락만으로 충분하다.
한계: 락 TTL(redis-lock-ttl)이 트랜잭션보다 먼저 끝나면 보호가 깨진다.
 */
@RequiredArgsConstructor
@Component
public class RedisLockSeatHoldExecutor implements SeatHoldExecutor {

	private final SeatQueryMapper seatQueryMapper;
	private final SeatLockRepository seatLockRepository;
	private final SeatHoldProperties seatHoldProperties;
	private final TransactionOperations transactionOperations;
	private final SeatHoldMetrics seatHoldMetrics;

	@Override
	public SeatHoldLockStrategy strategy() {
		return SeatHoldLockStrategy.REDIS_LOCK;
	}

	@Override
	public SeatHoldResult hold(Long seatId) {

		String token = UUID.randomUUID().toString();

		if (!seatLockRepository.tryLock(seatId, token, seatHoldProperties.redisLockTtl())) {
			seatHoldMetrics.recordLockConflict();
			return SeatHoldResult.REJECTED;
		}

		try {
			return transactionOperations.execute(status -> holdInTransaction(seatId));
		} finally {
			seatLockRepository.unlock(seatId, token);
		}
	}

	private SeatHoldResult holdInTransaction(Long seatId) {

		Optional<SeatRow> seat = seatQueryMapper.findById(seatId);
		if (seat.isEmpty()) {
			return SeatHoldResult.NOT_FOUND;
		}

		if (!SeatStatus.from(seat.get().status()).canTransitionTo(SeatStatus.HELD)) {
			return SeatHoldResult.REJECTED;
		}

		seatQueryMapper.holdSeat(seatId);
		return SeatHoldResult.HELD;
	}
}
