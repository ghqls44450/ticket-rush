package com.ticketrush.centralserver.application.seat.hold;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Duration;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionOperations;

import com.ticketrush.centralserver.domain.seat.SeatHoldLockStrategy;
import com.ticketrush.centralserver.infrastructure.cache.SeatLockRepository;
import com.ticketrush.centralserver.infrastructure.config.seat.SeatHoldProperties;
import com.ticketrush.centralserver.infrastructure.metrics.SeatHoldMetrics;
import com.ticketrush.centralserver.infrastructure.persistence.mapper.SeatQueryMapper;
import com.ticketrush.centralserver.infrastructure.persistence.model.SeatRow;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

@ExtendWith(MockitoExtension.class)
class RedisLockSeatHoldExecutorTest {

	private static final Duration LOCK_TTL = Duration.ofSeconds(3);

	@Mock
	private SeatQueryMapper seatQueryMapper;

	@Mock
	private SeatLockRepository seatLockRepository;

	private SimpleMeterRegistry meterRegistry;

	private RedisLockSeatHoldExecutor executor;

	@BeforeEach
	void setUp() {
		SeatHoldProperties properties = new SeatHoldProperties(SeatHoldLockStrategy.REDIS_LOCK, 3, LOCK_TTL);
		meterRegistry = new SimpleMeterRegistry();
		executor = new RedisLockSeatHoldExecutor(
			seatQueryMapper,
			seatLockRepository,
			properties,
			TransactionOperations.withoutTransaction(),
			new SeatHoldMetrics(meterRegistry, properties)
		);
	}

	@Test
	@DisplayName("락을 얻고 좌석이 AVAILABLE이면 HELD로 바꾸고 같은 token으로 락을 푼다")
	void 락_획득_후_HELD_그리고_해제() {
		when(seatLockRepository.tryLock(eq(1L), anyString(), eq(LOCK_TTL))).thenReturn(true);
		when(seatQueryMapper.findById(1L)).thenReturn(Optional.of(seat("AVAILABLE")));

		assertEquals(SeatHoldResult.HELD, executor.hold(1L));

		ArgumentCaptor<String> lockToken = ArgumentCaptor.forClass(String.class);
		verify(seatLockRepository).tryLock(eq(1L), lockToken.capture(), eq(LOCK_TTL));
		verify(seatQueryMapper).holdSeat(1L);
		verify(seatLockRepository).unlock(1L, lockToken.getValue());
		assertEquals(0.0, lockConflicts());
	}

	@Test
	@DisplayName("락을 못 얻으면 DB를 보지 않고 REJECTED")
	void 락_획득_실패하면_REJECTED() {
		when(seatLockRepository.tryLock(eq(1L), anyString(), eq(LOCK_TTL))).thenReturn(false);

		assertEquals(SeatHoldResult.REJECTED, executor.hold(1L));
		verifyNoInteractions(seatQueryMapper);
		verify(seatLockRepository, never()).unlock(anyLong(), anyString());
		assertEquals(1.0, lockConflicts());
	}

	@Test
	@DisplayName("락을 얻었어도 좌석이 이미 HELD면 REJECTED, 락은 푼다")
	void 락_획득_후_HELD면_REJECTED() {
		when(seatLockRepository.tryLock(eq(1L), anyString(), eq(LOCK_TTL))).thenReturn(true);
		when(seatQueryMapper.findById(1L)).thenReturn(Optional.of(seat("HELD")));

		assertEquals(SeatHoldResult.REJECTED, executor.hold(1L));
		verify(seatQueryMapper, never()).holdSeat(anyLong());
		verify(seatLockRepository).unlock(eq(1L), anyString());
	}

	@Test
	@DisplayName("DB 처리 중 예외가 나도 락은 푼다")
	void 예외가_나도_락_해제() {
		when(seatLockRepository.tryLock(eq(1L), anyString(), eq(LOCK_TTL))).thenReturn(true);
		when(seatQueryMapper.findById(1L)).thenThrow(new RuntimeException("db down"));

		assertThrows(RuntimeException.class, () -> executor.hold(1L));
		verify(seatLockRepository).unlock(eq(1L), anyString());
	}

	@Test
	@DisplayName("좌석이 없으면 NOT_FOUND")
	void 좌석이_없으면_NOT_FOUND() {
		when(seatLockRepository.tryLock(eq(999L), anyString(), eq(LOCK_TTL))).thenReturn(true);
		when(seatQueryMapper.findById(999L)).thenReturn(Optional.empty());

		assertEquals(SeatHoldResult.NOT_FOUND, executor.hold(999L));
	}

	private double lockConflicts() {
		return meterRegistry.get("seat.hold.lock.conflicts").counter().count();
	}

	private SeatRow seat(String status) {
		return new SeatRow(1L, 1L, "A-1", status, 10000);
	}
}
