package com.ticketrush.centralserver.application.seat.hold;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;

import com.ticketrush.centralserver.domain.seat.SeatHoldLockStrategy;

/*
실제 MySQL과 Redis에 같은 좌석 점유를 동시에 보내, 모든 락 전략이 정확히 한 건만 성공시키는지 검증한다.

전략 선택(app.seat-hold.lock-strategy)은 서버 시작 때 한 번 정해지므로,
전략마다 컨텍스트를 새로 띄우는 대신 빈으로 등록된 구현체를 직접 꺼내 같은 조건으로 실행한다.
@Sql은 반복 실행마다 다시 돌아 매번 seat 1이 AVAILABLE(version 0)인 상태에서 시작한다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = {
	"/sql/cleanup.sql",
	"/sql/seat-controller-test-data.sql"
})
class SeatHoldConcurrencyTest {

	private static final long SEAT_ID = 1L;
	private static final int THREAD_COUNT = 30;

	@Autowired
	private List<SeatHoldExecutor> seatHoldExecutors;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private StringRedisTemplate redisTemplate;

	@ParameterizedTest
	@EnumSource(SeatHoldLockStrategy.class)
	@DisplayName("같은 좌석에 동시에 점유를 요청하면 전략과 상관없이 한 건만 성공한다")
	void 동시_점유는_한_건만_성공(SeatHoldLockStrategy strategy) throws Exception {

		SeatHoldExecutor executor = executorOf(strategy);

		ExecutorService pool = Executors.newFixedThreadPool(THREAD_COUNT);
		CountDownLatch startLatch = new CountDownLatch(1);
		CountDownLatch doneLatch = new CountDownLatch(THREAD_COUNT);

		Map<SeatHoldResult, AtomicInteger> results = new ConcurrentHashMap<>();
		AtomicInteger errors = new AtomicInteger();

		for (int i = 0; i < THREAD_COUNT; i++) {
			pool.submit(() -> {
				try {
					startLatch.await();
					SeatHoldResult result = executor.hold(SEAT_ID);
					results.computeIfAbsent(result, key -> new AtomicInteger()).incrementAndGet();
				} catch (Exception e) {
					errors.incrementAndGet();
				} finally {
					doneLatch.countDown();
				}
			});
		}
		startLatch.countDown();

		boolean finished = doneLatch.await(10, TimeUnit.SECONDS);
		pool.shutdown();

		assertTrue(finished);
		assertEquals(0, errors.get());
		assertEquals(1, count(results, SeatHoldResult.HELD));
		assertEquals(THREAD_COUNT - 1, count(results, SeatHoldResult.REJECTED));

		// UPDATE가 정확히 한 번 실행됐다면 version은 0에서 1이 된다.
		Map<String, Object> seat = jdbcTemplate.queryForMap("SELECT status, version FROM seat WHERE id = ?", SEAT_ID);
		assertEquals("HELD", seat.get("status"));
		assertEquals(1L, ((Number)seat.get("version")).longValue());

		// Redis 락은 처리 뒤 남아 있으면 안 된다.
		assertFalse(Boolean.TRUE.equals(redisTemplate.hasKey("seat:lock:" + SEAT_ID)));
	}

	private SeatHoldExecutor executorOf(SeatHoldLockStrategy strategy) {
		return seatHoldExecutors.stream()
			.filter(executor -> executor.strategy() == strategy)
			.findFirst()
			.orElseThrow();
	}

	private int count(Map<SeatHoldResult, AtomicInteger> results, SeatHoldResult result) {
		AtomicInteger value = results.get(result);
		return value == null ? 0 : value.get();
	}
}
