package com.ticketrush.centralserver.application.seat.hold;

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

import com.ticketrush.centralserver.domain.seat.SeatHoldLockStrategy;
import com.ticketrush.centralserver.infrastructure.config.seat.SeatHoldProperties;
import com.ticketrush.centralserver.infrastructure.metrics.SeatHoldMetrics;
import com.ticketrush.centralserver.infrastructure.persistence.mapper.SeatQueryMapper;
import com.ticketrush.centralserver.infrastructure.persistence.model.SeatVersionRow;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

@ExtendWith(MockitoExtension.class)
class OptimisticSeatHoldExecutorTest {

	private static final int MAX_RETRIES = 2;

	@Mock
	private SeatQueryMapper seatQueryMapper;

	private SimpleMeterRegistry meterRegistry;

	private OptimisticSeatHoldExecutor executor;

	@BeforeEach
	void setUp() {
		SeatHoldProperties properties =
			new SeatHoldProperties(SeatHoldLockStrategy.OPTIMISTIC, MAX_RETRIES, Duration.ofSeconds(3));
		meterRegistry = new SimpleMeterRegistry();
		executor = new OptimisticSeatHoldExecutor(
			seatQueryMapper,
			properties,
			new SeatHoldMetrics(meterRegistry, properties)
		);
	}

	@Test
	@DisplayName("읽은 version 그대로면 한 번에 HELD")
	void version_일치하면_HELD() {
		when(seatQueryMapper.findVersionById(1L)).thenReturn(Optional.of(seat("AVAILABLE", 0L)));
		when(seatQueryMapper.holdSeatIfVersionMatches(1L, 0L)).thenReturn(1);

		assertEquals(SeatHoldResult.HELD, executor.hold(1L));
		assertEquals(0.0, lockConflicts());
	}

	@Test
	@DisplayName("version 충돌 뒤 다시 읽어 HELD를 보면 REJECTED")
	void 충돌_뒤_HELD를_읽으면_REJECTED() {
		when(seatQueryMapper.findVersionById(1L))
			.thenReturn(Optional.of(seat("AVAILABLE", 0L)))
			.thenReturn(Optional.of(seat("HELD", 1L)));
		when(seatQueryMapper.holdSeatIfVersionMatches(1L, 0L)).thenReturn(0);

		assertEquals(SeatHoldResult.REJECTED, executor.hold(1L));
		verify(seatQueryMapper, times(2)).findVersionById(1L);
		assertEquals(1.0, lockConflicts());
	}

	@Test
	@DisplayName("version 충돌 뒤 다시 읽어 AVAILABLE이면 재시도해 HELD")
	void 충돌_뒤_재시도로_HELD() {
		when(seatQueryMapper.findVersionById(1L))
			.thenReturn(Optional.of(seat("AVAILABLE", 0L)))
			.thenReturn(Optional.of(seat("AVAILABLE", 2L)));
		when(seatQueryMapper.holdSeatIfVersionMatches(1L, 0L)).thenReturn(0);
		when(seatQueryMapper.holdSeatIfVersionMatches(1L, 2L)).thenReturn(1);

		assertEquals(SeatHoldResult.HELD, executor.hold(1L));
		assertEquals(1.0, lockConflicts());
	}

	@Test
	@DisplayName("재시도 횟수를 다 쓰면 REJECTED")
	void 재시도_소진하면_REJECTED() {
		when(seatQueryMapper.findVersionById(1L)).thenReturn(Optional.of(seat("AVAILABLE", 0L)));
		when(seatQueryMapper.holdSeatIfVersionMatches(1L, 0L)).thenReturn(0);

		assertEquals(SeatHoldResult.REJECTED, executor.hold(1L));
		verify(seatQueryMapper, times(MAX_RETRIES + 1)).holdSeatIfVersionMatches(1L, 0L);
		assertEquals(MAX_RETRIES + 1, lockConflicts());
	}

	@Test
	@DisplayName("좌석이 없으면 NOT_FOUND")
	void 좌석이_없으면_NOT_FOUND() {
		when(seatQueryMapper.findVersionById(999L)).thenReturn(Optional.empty());

		assertEquals(SeatHoldResult.NOT_FOUND, executor.hold(999L));
	}

	private double lockConflicts() {
		return meterRegistry.get("seat.hold.lock.conflicts").counter().count();
	}

	private SeatVersionRow seat(String status, Long version) {
		return new SeatVersionRow(1L, status, version);
	}
}
