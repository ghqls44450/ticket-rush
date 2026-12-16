package com.ticketrush.centralserver.application.seat.hold;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ticketrush.centralserver.domain.seat.SeatHoldLockStrategy;
import com.ticketrush.centralserver.infrastructure.persistence.mapper.SeatQueryMapper;

import lombok.RequiredArgsConstructor;

/*
UPDATE seat SET status = 'HELD' WHERE id = ? AND status = 'AVAILABLE'
검사와 변경이 한 문장이라, 동시에 와도 행 잠금을 먼저 얻은 요청만 1건을 바꾸고 나머지는 0건이 된다.
0건이면 좌석이 없는지, 이미 점유됐는지 한 번 더 조회해 구분한다.
 */
@RequiredArgsConstructor
@Component
public class ConditionalUpdateSeatHoldExecutor implements SeatHoldExecutor {

	private final SeatQueryMapper seatQueryMapper;

	@Override
	public SeatHoldLockStrategy strategy() {
		return SeatHoldLockStrategy.CONDITIONAL_UPDATE;
	}

	@Transactional
	@Override
	public SeatHoldResult hold(Long seatId) {

		if (seatQueryMapper.holdSeatIfAvailable(seatId) == 1) {
			return SeatHoldResult.HELD;
		}

		if (seatQueryMapper.findById(seatId).isEmpty()) {
			return SeatHoldResult.NOT_FOUND;
		}

		return SeatHoldResult.REJECTED;
	}
}
