package com.ticketrush.centralserver.infrastructure.persistence.model;

public record SeatVersionRow(
	Long id,
	String status,
	Long version
) {
}
