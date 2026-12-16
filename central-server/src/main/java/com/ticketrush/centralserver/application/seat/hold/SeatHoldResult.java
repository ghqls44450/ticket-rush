package com.ticketrush.centralserver.application.seat.hold;

/*
점유 전략 실행 결과. 응답 코드와 지표 기록은 SeatHoldService가 이 결과로 정한다.
 */
public enum SeatHoldResult {
	HELD,
	REJECTED,
	NOT_FOUND
}
