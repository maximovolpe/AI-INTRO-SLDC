package com.epam.carrepair.service.dto;

/**
 * A vehicle found by the search; {@code id} leads to the vehicle card, {@code customerId} and {@code ownerName} to its
 * current owner.
 */
public record SearchVehicleResult(
		Long id,
		Long customerId,
		String ownerName,
		String make,
		String model,
		Integer modelYear,
		String vin,
		String licensePlate) {
}
