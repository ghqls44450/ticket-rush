package com.ticketrush.centralserver.infrastructure.config.seat;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import com.ticketrush.centralserver.domain.seat.SeatHoldLockStrategy;

/*
좌석 점유 설정.
app.seat-hold.lock-strategy (환경변수 SEAT_HOLD_LOCK_STRATEGY)로 점유 락 전략을 고른다. 기본값은 OPTIMISTIC.
- optimistic-max-retries: OPTIMISTIC에서 version 충돌 시 다시 읽어 재시도하는 최대 횟수
- redis-lock-ttl: REDIS_LOCK 좌석 락의 만료 시간. 락을 잡은 요청이 죽어도 이 시간이 지나면 풀린다.
  DB 트랜잭션보다 충분히 길어야 한다. 짧으면 트랜잭션 도중 락이 풀려 다른 요청이 들어올 수 있다.
 */
@ConfigurationProperties(prefix = "app.seat-hold")
public record SeatHoldProperties(
	@DefaultValue("OPTIMISTIC") SeatHoldLockStrategy lockStrategy,
	@DefaultValue("3") int optimisticMaxRetries,
	@DefaultValue("3s") Duration redisLockTtl
) {
}
