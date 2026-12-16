package com.ticketrush.centralserver.domain.seat;

/*
좌석 점유(AVAILABLE -> HELD)에서 같은 좌석의 중복 점유를 막는 방식.
같은 트래픽을 전략별로 보내 성공률, 응답 시간, 충돌 비용을 비교하기 위해 설정으로 교체한다.
 */
public enum SeatHoldLockStrategy {

	/* UPDATE ... WHERE status = 'AVAILABLE' 한 문장으로 검사와 변경을 합친다. */
	CONDITIONAL_UPDATE,
	;
}
