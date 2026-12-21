package com.epam.carrepair.service.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/vehicles} and {@code PUT /api/vehicles/{id}} (the update replaces every field).
 *
 * @param customerId the owner; on update, a value that differs from the current owner transfers the vehicle
 * @param modelYear  optional; from 1900 to next year
 * @param vin        stored trimmed and upper-case; unique across all vehicles, including deleted ones
 * @param licensePlate stored trimmed and upper-case
 * @param color      optional; a blank value means none
 */
public record VehicleRequest(
		@NotNull Long customerId,
		@NotBlank @Size(max = 100) String make,
		@NotBlank @Size(max = 100) String model,
		@ModelYear Integer modelYear,
		@NotBlank @Size(max = 32) @Vin String vin,
		@NotBlank @Size(max = 32) String licensePlate,
		@NotNull @Min(0) Integer mileage,
		@Size(max = 50) String color) {
}
