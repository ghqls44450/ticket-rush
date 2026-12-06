package com.ticketrush.requestserver.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import com.ticketrush.requestserver.mode.TrafficMode;

@ConfigurationProperties(prefix = "traffic")
public record TrafficProperties(
	TrafficMode mode,
	int requestCount,
	long seatIdStart,
	long intervalMs,
	int concurrency
) {
}
