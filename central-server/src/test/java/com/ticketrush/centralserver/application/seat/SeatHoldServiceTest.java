package com.ticketrush.centralserver.application.seat;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.Duration;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.ticketrush.centralserver.infrastructure.cache.SeatHoldCacheRepository;
import com.ticketrush.centralserver.infrastructure.metrics.SeatHoldMetrics;
import com.ticketrush.centralserver.infrastructure.persistence.mapper.SeatQueryMapper;
import com.ticketrush.centralserver.infrastructure.persistence.model.SeatRow;
import com.ticketrush.centralserver.support.exception.ApiException;
import com.ticketrush.centralserver.support.exception.ErrorCode;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

@ExtendWith(MockitoExtension.class)
class SeatHoldServiceTest {

	private static final Duration SEAT_HOLD_TTL = Duration.ofMinutes(5);

	@Mock
	private SeatQueryMapper seatQueryMapper;

	@Mock
	private SeatHoldCacheRepository seatHoldCacheRepository;

	private SimpleMeterRegistry meterRegistry;

	private SeatHoldService seatHoldService;

	@BeforeEach
	void setUp() {
		meterRegistry = new SimpleMeterRegistry();
		seatHoldService = new SeatHoldService(
			seatQueryMapper,
			seatHoldCacheRepository,
			new SeatHoldMetrics(meterRegistry)
		);
	}

	private double holdAttempts(String result) {
		return meterRegistry.get("seat.hold.attempts").tag("result", result).counter().count();
	}

	@Test
	@DisplayName("좌석 점유 성공 시 Redis 홀드 TTL을 저장한다")
	void 좌석_점유_성공_시_Redis_홀드_TTL_저장() {

		when(seatQueryMapper.holdSeatIfAvailable(1L))
			.thenReturn(1);

		seatHoldService.holdSeat(1L);

		verify(seatHoldCacheRepository, times(1))
			.saveHold(1L, SEAT_HOLD_TTL);
		assertEquals(1.0, holdAttempts("success"));
		assertEquals(0.0, holdAttempts("rejected"));
	}

	@Test
	@DisplayName("좌석 점유 실패 시 Redis 홀드 TTL을 저장하지 않는다")
	void 좌석_점유_실패_시_Redis_홀드_TTL_미저장() {

		when(seatQueryMapper.holdSeatIfAvailable(1L))
			.thenReturn(0);
		when(seatQueryMapper.findById(1L))
			.thenReturn(Optional.of(new SeatRow(1L, 1L, "A-1", "HELD", 10000)));

		ApiException exception = assertThrows(ApiException.class,
			() -> seatHoldService.holdSeat(1L));

		assertEquals(ErrorCode.SEAT_CANNOT_BE_HELD, exception.getErrorCode());

		verify(seatHoldCacheRepository, never())
			.saveHold(anyLong(), any(Duration.class));
		assertEquals(1.0, holdAttempts("rejected"));
		assertEquals(0.0, holdAttempts("success"));
	}

	@Test
	@DisplayName("존재하지 않는 좌석 점유 시 not_found 지표를 남긴다")
	void 존재하지_않는_좌석_점유_시_not_found_지표_기록() {

		when(seatQueryMapper.holdSeatIfAvailable(999L))
			.thenReturn(0);
		when(seatQueryMapper.findById(999L))
			.thenReturn(Optional.empty());

		ApiException exception = assertThrows(ApiException.class,
			() -> seatHoldService.holdSeat(999L));

		assertEquals(ErrorCode.SEAT_NOT_FOUND, exception.getErrorCode());
		assertEquals(1.0, holdAttempts("not_found"));
		assertEquals(0.0, holdAttempts("rejected"));
	}
}