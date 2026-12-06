package com.ticketrush.requestserver.config;

import java.time.Duration;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.client.WebClient;

import reactor.netty.http.client.HttpClient;

@Configuration
public class HttpClientConfig {

	@Bean
	public WebClient centralServerWebClient(CentralServerProperties properties) {
		HttpClient httpClient = HttpClient.create()
			.responseTimeout(Duration.ofMillis(properties.timeoutMs()));

		return WebClient.builder()
			.baseUrl(properties.baseUrl())
			.clientConnector(new ReactorClientHttpConnector(httpClient))
			.build();
	}

}
