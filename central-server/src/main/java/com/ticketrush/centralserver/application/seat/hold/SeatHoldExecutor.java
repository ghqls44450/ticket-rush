package com.ticketrush.centralserver.application.seat.hold;

import com.ticketrush.centralserver.domain.seat.SeatHoldLockStrategy;

/*
좌석 하나를 AVAILABLE -> HELD로 바꾸는 방식을 전략별로 구현한다.
트랜잭션 경계는 구현체가 정한다. (Redis 락은 커밋 뒤에 풀어야 해서 트랜잭션이 락 안쪽에 있어야 한다)
 */
public interface SeatHoldExecutor {

	SeatHoldLockStrategy strategy();

	SeatHoldResult hold(Long seatId);
}
