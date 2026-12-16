package com.ticketrush.centralserver.application.seat.hold;

import java.util.Optional;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ticketrush.centralserver.domain.seat.SeatHoldLockStrategy;
import com.ticketrush.centralserver.domain.seat.SeatStatus;
import com.ticketrush.centralserver.infrastructure.persistence.mapper.SeatQueryMapper;
import com.ticketrush.centralserver.infrastructure.persistence.model.SeatRow;

import lombok.RequiredArgsConstructor;

/*
SELECT ... FOR UPDATE로 좌석 행을 잠그고, 상태 전이 규칙을 검사한 뒤 바꾼다.
같은 좌석 요청은 앞 트랜잭션이 커밋할 때까지 잠금을 기다리고, 깨어나면 이미 HELD인 최신 행을 읽어 거절된다.
검사는 코드에서 하므로 UPDATE에는 상태 조건을 두지 않는다. (잠금이 검사와 변경 사이를 보호한다)
 */
@RequiredArgsConstructor
@Component
public class PessimisticSeatHoldExecutor implements SeatHoldExecutor {

	private final SeatQueryMapper seatQueryMapper;

	@Override
	public SeatHoldLockStrategy strategy() {
		return SeatHoldLockStrategy.PESSIMISTIC;
	}

	@Transactional
	@Override
	public SeatHoldResult hold(Long seatId) {

		Optional<SeatRow> seat = seatQueryMapper.findByIdForUpdate(seatId);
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
