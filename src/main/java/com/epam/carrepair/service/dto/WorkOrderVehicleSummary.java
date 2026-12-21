package com.epam.carrepair.service.dto;

/**
 * The vehicle of an order as shown on it. It describes the car that was serviced, whoever owns it today, and it is
 * still shown when the vehicle was soft-deleted ({@code deleted}).
 */
public record WorkOrderVehicleSummary(
		Long id,
		String make,
		String model,
		Integer modelYear,
		String vin,
		String licensePlate,
		boolean deleted) {
}
