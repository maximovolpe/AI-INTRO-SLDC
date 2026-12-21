package com.epam.carrepair.service.dto;

import java.time.Instant;

/**
 * A vehicle as shown to ADMIN and to its current owner. {@code deleted} is true only for an ADMIN lookup by id: lists
 * never contain deleted vehicles and a customer never sees one.
 */
public record VehicleResponse(
		Long id,
		Long customerId,
		String make,
		String model,
		Integer modelYear,
		String vin,
		String licensePlate,
		int mileage,
		String color,
		boolean deleted,
		Instant deletedAt) {
}
