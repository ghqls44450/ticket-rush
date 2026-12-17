package com.ticketrush.requestserver.client;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import lombok.RequiredArgsConstructor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@RequiredArgsConstructor
@Component
public class CentralServerClient {

	@Qualifier("centralServerWebClient")
	private final WebClient webClient;

	public CentralServerResponse holdSeat(Long seatId) {
		ResponseEntity<String> response = webClient.post()
			.uri("/api/v1/seats/{seatId}/hold", seatId)
			.retrieve()
			.toEntity(String.class)
			.block();

		if (response == null) {
			throw new IllegalStateException("central server response is null");
		}

		return new CentralServerResponse(
			response.getStatusCode().value(),
			response.getBody()
		);
	}

	/*
	측정 전에 health 요청을 connections개 동시에 보내 커넥션을 미리 열어 둔다.
	새 JVM의 첫 요청은 DNS 조회와 Netty 초기화, TCP 연결 비용을 함께 치르는데,
	동시에 출발한 요청이 모두 이 비용을 기다려 응답 시간이 서버 처리와 무관하게 커진다.
	결과는 쓰지 않으며 실패해도 측정은 그대로 진행한다.
	 */
	public void warmUp(int connections) {
		Flux.range(0, connections)
			.flatMap(i -> webClient.get()
				.uri("/actuator/health")
				.retrieve()
				.toBodilessEntity()
				.onErrorResume(e -> Mono.empty()), connections)
			.blockLast();
	}

}
