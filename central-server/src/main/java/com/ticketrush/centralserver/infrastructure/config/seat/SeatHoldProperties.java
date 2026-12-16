package com.ticketrush.centralserver.infrastructure.config.seat;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import com.ticketrush.centralserver.domain.seat.SeatHoldLockStrategy;

/*
좌석 점유 설정.
app.seat-hold.lock-strategy (환경변수 SEAT_HOLD_LOCK_STRATEGY)로 점유 락 전략을 고른다.
 */
@ConfigurationProperties(prefix = "app.seat-hold")
public record SeatHoldProperties(
	@DefaultValue("CONDITIONAL_UPDATE") SeatHoldLockStrategy lockStrategy
) {
}
