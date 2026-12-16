package com.ticketrush.centralserver.infrastructure.cache;

import java.time.Duration;
import java.util.List;

import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Repository;

import lombok.RequiredArgsConstructor;

/*
좌석 단위 Redis 락. (REDIS_LOCK 점유 전략)

- 획득: SET seat:lock:{id} {token} NX PX {ttl}. 키가 없을 때만 저장되므로 동시에 시도해도 한 요청만 성공한다.
- 해제: 내 token일 때만 지운다. 내 락이 TTL로 풀린 뒤 다른 요청이 잡은 락을 지우지 않기 위해,
  GET 비교와 DEL을 Lua 스크립트 하나로 실행한다. (Redis는 스크립트를 중간에 끼어들기 없이 실행한다)
 */
@RequiredArgsConstructor
@Repository
public class SeatLockRepository {

	private static final String SEAT_LOCK_KEY_PREFIX = "seat:lock:";

	private static final RedisScript<Long> UNLOCK_SCRIPT = new DefaultRedisScript<>(
		"if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end",
		Long.class
	);

	private final RedisTemplate<String, String> redisTemplate;

	public boolean tryLock(Long seatId, String token, Duration ttl) {
		return Boolean.TRUE.equals(redisTemplate.opsForValue().setIfAbsent(key(seatId), token, ttl));
	}

	public void unlock(Long seatId, String token) {
		redisTemplate.execute(UNLOCK_SCRIPT, List.of(key(seatId)), token);
	}

	private String key(Long seatId) {
		return SEAT_LOCK_KEY_PREFIX + seatId;
	}
}
