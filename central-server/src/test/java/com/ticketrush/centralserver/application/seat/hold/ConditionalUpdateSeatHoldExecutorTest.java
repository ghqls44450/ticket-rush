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
class ConditionalUpdateSeatHoldExecutorTest {

	@Mock
	private SeatQueryMapper seatQueryMapper;

	@InjectMocks
	private ConditionalUpdateSeatHoldExecutor executor;

	@Test
	@DisplayName("조건부 UPDATE가 1건을 바꾸면 HELD")
	void 변경_1건이면_HELD() {
		when(seatQueryMapper.holdSeatIfAvailable(1L)).thenReturn(1);

		assertEquals(SeatHoldResult.HELD, executor.hold(1L));
		verify(seatQueryMapper, never()).findById(anyLong());
	}

	@Test
	@DisplayName("변경 0건이고 좌석이 있으면 REJECTED")
	void 변경_0건_좌석_있으면_REJECTED() {
		when(seatQueryMapper.holdSeatIfAvailable(1L)).thenReturn(0);
		when(seatQueryMapper.findById(1L))
			.thenReturn(Optional.of(new SeatRow(1L, 1L, "A-1", "HELD", 10000)));

		assertEquals(SeatHoldResult.REJECTED, executor.hold(1L));
	}

	@Test
	@DisplayName("변경 0건이고 좌석이 없으면 NOT_FOUND")
	void 변경_0건_좌석_없으면_NOT_FOUND() {
		when(seatQueryMapper.holdSeatIfAvailable(999L)).thenReturn(0);
		when(seatQueryMapper.findById(999L)).thenReturn(Optional.empty());

		assertEquals(SeatHoldResult.NOT_FOUND, executor.hold(999L));
	}
}
