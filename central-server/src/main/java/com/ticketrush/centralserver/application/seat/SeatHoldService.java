package com.ticketrush.centralserver.application.seat;

import java.time.Duration;
import java.util.List;

import org.springframework.stereotype.Service;

import com.ticketrush.centralserver.application.seat.hold.SeatHoldExecutor;
import com.ticketrush.centralserver.application.seat.hold.SeatHoldResult;
import com.ticketrush.centralserver.domain.seat.SeatHoldLockStrategy;
import com.ticketrush.centralserver.domain.seat.SeatStatus;
import com.ticketrush.centralserver.infrastructure.cache.SeatHoldCacheRepository;
import com.ticketrush.centralserver.infrastructure.config.seat.SeatHoldProperties;
import com.ticketrush.centralserver.infrastructure.metrics.SeatHoldMetrics;
import com.ticketrush.centralserver.interfaces.api.seat.dto.SeatHoldResponse;
import com.ticketrush.centralserver.support.exception.ApiException;
import com.ticketrush.centralserver.support.exception.ErrorCode;

import lombok.extern.slf4j.Slf4j;

/*
설정된 락 전략으로 좌석을 점유하고, 결과에 따라 Redis 점유 표시, 지표, 응답을 정한다.
DB 반영은 전략 구현체의 트랜잭션에서 끝나므로, Redis 저장은 커밋 뒤에 한다.
Redis 점유 키는 보조 기록이라 저장에 실패해도 점유 성공은 되돌리지 않는다. (DB held_at 기준으로 만료 복구)
 */
@Slf4j
@Service
public class SeatHoldService {

	private static final Duration SEAT_HOLD_TTL = Duration.ofMinutes(5);

	private final SeatHoldExecutor seatHoldExecutor;
	private final SeatHoldCacheRepository seatHoldCacheRepository;
	private final SeatHoldMetrics seatHoldMetrics;

	public SeatHoldService(
		List<SeatHoldExecutor> seatHoldExecutors,
		SeatHoldProperties seatHoldProperties,
		SeatHoldCacheRepository seatHoldCacheRepository,
		SeatHoldMetrics seatHoldMetrics
	) {
		this.seatHoldExecutor = selectExecutor(seatHoldExecutors, seatHoldProperties.lockStrategy());
		this.seatHoldCacheRepository = seatHoldCacheRepository;
		this.seatHoldMetrics = seatHoldMetrics;
		log.info("좌석 점유 락 전략 - {}", seatHoldExecutor.strategy());
	}

	public SeatHoldResponse holdSeat(Long seatId) {

		SeatHoldResult result = seatHoldExecutor.hold(seatId);

		switch (result) {
			case HELD -> {
				saveHoldQuietly(seatId);
				seatHoldMetrics.recordSuccess();
				return new SeatHoldResponse(seatId, SeatStatus.HELD.name());
			}
			case NOT_FOUND -> {
				seatHoldMetrics.recordNotFound();
				throw new ApiException(ErrorCode.SEAT_NOT_FOUND);
			}
			default -> {
				seatHoldMetrics.recordRejected();
				throw new ApiException(ErrorCode.SEAT_CANNOT_BE_HELD);
			}
		}
	}

	private void saveHoldQuietly(Long seatId) {
		try {
			seatHoldCacheRepository.saveHold(seatId, SEAT_HOLD_TTL);
		} catch (Exception e) {
			log.warn("Redis hold key 저장 실패. seatId={}", seatId, e);
		}
	}

	private static SeatHoldExecutor selectExecutor(List<SeatHoldExecutor> executors, SeatHoldLockStrategy strategy) {
		return executors.stream()
			.filter(executor -> executor.strategy() == strategy)
			.findFirst()
			.orElseThrow(() -> new IllegalStateException("좌석 점유 락 전략 구현체가 없습니다. strategy=" + strategy));
	}
}
