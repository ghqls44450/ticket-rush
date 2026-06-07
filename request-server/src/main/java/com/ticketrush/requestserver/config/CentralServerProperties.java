package com.ticketrush.requestserver.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "central-server")
public record CentralServerProperties(
	String baseUrl,
	int timeoutMs
) {
}
