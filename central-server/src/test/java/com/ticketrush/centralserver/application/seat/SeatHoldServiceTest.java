package com.ticketrush.centralserver.application.seat;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.ticketrush.centralserver.application.seat.hold.SeatHoldExecutor;
import com.ticketrush.centralserver.application.seat.hold.SeatHoldResult;
import com.ticketrush.centralserver.domain.seat.SeatHoldLockStrategy;
import com.ticketrush.centralserver.infrastructure.cache.SeatHoldCacheRepository;
import com.ticketrush.centralserver.infrastructure.config.seat.SeatHoldProperties;
import com.ticketrush.centralserver.infrastructure.metrics.SeatHoldMetrics;
import com.ticketrush.centralserver.support.exception.ApiException;
import com.ticketrush.centralserver.support.exception.ErrorCode;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

@ExtendWith(MockitoExtension.class)
class SeatHoldServiceTest {

	private static final Duration SEAT_HOLD_TTL = Duration.ofMinutes(5);
	private static final SeatHoldLockStrategy STRATEGY = SeatHoldLockStrategy.CONDITIONAL_UPDATE;

	@Mock
	private SeatHoldExecutor seatHoldExecutor;

	@Mock
	private SeatHoldCacheRepository seatHoldCacheRepository;

	private SimpleMeterRegistry meterRegistry;

	private SeatHoldService seatHoldService;

	@BeforeEach
	void setUp() {
		meterRegistry = new SimpleMeterRegistry();
		when(seatHoldExecutor.strategy()).thenReturn(STRATEGY);
		SeatHoldProperties properties = new SeatHoldProperties(STRATEGY, 3, Duration.ofSeconds(3));
		seatHoldService = new SeatHoldService(
			List.of(seatHoldExecutor),
			properties,
			seatHoldCacheRepository,
			new SeatHoldMetrics(meterRegistry, properties)
		);
	}

	private double holdAttempts(String result) {
		return meterRegistry.get("seat.hold.attempts")
			.tag("strategy", STRATEGY.name())
			.tag("result", result)
			.counter()
			.count();
	}

	@Test
	@DisplayName("좌석 점유 성공 시 Redis 홀드 TTL을 저장한다")
	void 좌석_점유_성공_시_Redis_홀드_TTL_저장() {

		when(seatHoldExecutor.hold(1L)).thenReturn(SeatHoldResult.HELD);

		seatHoldService.holdSeat(1L);

		verify(seatHoldCacheRepository, times(1)).saveHold(1L, SEAT_HOLD_TTL);
		assertEquals(1.0, holdAttempts("success"));
		assertEquals(0.0, holdAttempts("rejected"));
	}

	@Test
	@DisplayName("Redis 홀드 저장에 실패해도 점유 성공으로 응답한다")
	void Redis_홀드_저장_실패해도_점유_성공() {

		when(seatHoldExecutor.hold(1L)).thenReturn(SeatHoldResult.HELD);
		doThrow(new RuntimeException("redis down"))
			.when(seatHoldCacheRepository).saveHold(1L, SEAT_HOLD_TTL);

		assertDoesNotThrow(() -> seatHoldService.holdSeat(1L));
		assertEquals(1.0, holdAttempts("success"));
	}

	@Test
	@DisplayName("좌석 점유 실패 시 Redis 홀드 TTL을 저장하지 않는다")
	void 좌석_점유_실패_시_Redis_홀드_TTL_미저장() {

		when(seatHoldExecutor.hold(1L)).thenReturn(SeatHoldResult.REJECTED);

		ApiException exception = assertThrows(ApiException.class,
			() -> seatHoldService.holdSeat(1L));

		assertEquals(ErrorCode.SEAT_CANNOT_BE_HELD, exception.getErrorCode());
		verify(seatHoldCacheRepository, never()).saveHold(anyLong(), any(Duration.class));
		assertEquals(1.0, holdAttempts("rejected"));
		assertEquals(0.0, holdAttempts("success"));
	}

	@Test
	@DisplayName("존재하지 않는 좌석 점유 시 not_found 지표를 남긴다")
	void 존재하지_않는_좌석_점유_시_not_found_지표_기록() {

		when(seatHoldExecutor.hold(999L)).thenReturn(SeatHoldResult.NOT_FOUND);

		ApiException exception = assertThrows(ApiException.class,
			() -> seatHoldService.holdSeat(999L));

		assertEquals(ErrorCode.SEAT_NOT_FOUND, exception.getErrorCode());
		assertEquals(1.0, holdAttempts("not_found"));
		assertEquals(0.0, holdAttempts("rejected"));
	}

	@Test
	@DisplayName("설정한 전략의 구현체가 없으면 시작에 실패한다")
	void 전략_구현체가_없으면_시작_실패() {

		SeatHoldProperties properties = new SeatHoldProperties(STRATEGY, 3, Duration.ofSeconds(3));

		assertThrows(IllegalStateException.class, () -> new SeatHoldService(
			List.of(),
			properties,
			seatHoldCacheRepository,
			new SeatHoldMetrics(meterRegistry, properties)
		));
	}
}
