package com.ticketrush.requestserver.client;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import lombok.RequiredArgsConstructor;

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

}
