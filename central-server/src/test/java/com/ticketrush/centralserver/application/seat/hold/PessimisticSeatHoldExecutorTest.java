package com.ticketrush.centralserver.application.seat.hold;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.ticketrush.centralserver.infrastructure.persistence.mapper.SeatQueryMapper;
import com.ticketrush.centralserver.infrastructure.persistence.model.SeatRow;

@ExtendWith(MockitoExtension.class)
class PessimisticSeatHoldExecutorTest {

	@Mock
	private SeatQueryMapper seatQueryMapper;

	@InjectMocks
	private PessimisticSeatHoldExecutor executor;

	@Test
	@DisplayName("잠근 좌석이 AVAILABLE이면 HELD로 바꾼다")
	void 잠근_좌석이_AVAILABLE이면_HELD() {
		when(seatQueryMapper.findByIdForUpdate(1L)).thenReturn(Optional.of(seat("AVAILABLE")));

		assertEquals(SeatHoldResult.HELD, executor.hold(1L));
		verify(seatQueryMapper).holdSeat(1L);
	}

	@Test
	@DisplayName("잠근 좌석이 이미 HELD면 바꾸지 않고 REJECTED")
	void 잠근_좌석이_HELD면_REJECTED() {
		when(seatQueryMapper.findByIdForUpdate(1L)).thenReturn(Optional.of(seat("HELD")));

		assertEquals(SeatHoldResult.REJECTED, executor.hold(1L));
		verify(seatQueryMapper, never()).holdSeat(anyLong());
	}

	@Test
	@DisplayName("좌석이 없으면 NOT_FOUND")
	void 좌석이_없으면_NOT_FOUND() {
		when(seatQueryMapper.findByIdForUpdate(999L)).thenReturn(Optional.empty());

		assertEquals(SeatHoldResult.NOT_FOUND, executor.hold(999L));
	}

	private SeatRow seat(String status) {
		return new SeatRow(1L, 1L, "A-1", status, 10000);
	}
}
