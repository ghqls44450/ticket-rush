package com.ticketrush.requestserver.client;

public record CentralServerResponse(
	int statusCode,
	String body
) {
}
