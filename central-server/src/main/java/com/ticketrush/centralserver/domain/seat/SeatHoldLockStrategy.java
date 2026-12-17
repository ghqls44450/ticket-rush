package com.ticketrush.centralserver.domain.seat;

/*
좌석 점유(AVAILABLE -> HELD)에서 같은 좌석의 중복 점유를 막는 방식.
같은 트래픽을 전략별로 보내 성공률, 응답 시간, 충돌 비용을 비교하기 위해 설정으로 교체한다.
 */
public enum SeatHoldLockStrategy {

	/* UPDATE ... WHERE status = 'AVAILABLE' 한 문장으로 검사와 변경을 합친다. */
	CONDITIONAL_UPDATE,

	/* SELECT ... FOR UPDATE로 행을 잠근 뒤 상태를 검사하고 바꾼다. 같은 좌석 요청은 잠금을 기다린다. */
	PESSIMISTIC,

	/* 잠금 없이 읽고, 읽은 version이 그대로일 때만 바꾼다. 충돌하면 다시 읽어 재시도한다. (기본값) */
	OPTIMISTIC,

	/* Redis SET NX로 좌석 락을 얻은 요청만 DB를 읽고 바꾼다. 락을 못 얻으면 바로 거절한다. */
	REDIS_LOCK,
	;
}
