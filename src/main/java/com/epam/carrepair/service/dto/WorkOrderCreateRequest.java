package com.epam.carrepair.service.dto;

import java.time.Instant;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/work-orders}. The order is created as an Appointment with a total of 0.00; the responsible
 * advisor is the caller's employee and is never taken from the request.
 *
 * @param customerId the customer the order is placed under; fixed for the life of the order
 * @param vehicleId  must currently belong to that customer; fixed for the life of the order
 * @param complaint  optional at this stage (an appointment may exist before the complaint is written down; opening the
 *                   work order requires one); a blank value means none
 * @param mechanicId optional; must be an active mechanic
 * @param intakeDate optional; defaults to the time of creation
 */
public record WorkOrderCreateRequest(
		@NotNull @Positive Long customerId,
		@NotNull @Positive Long vehicleId,
		@Size(max = 2000) String complaint,
		@Positive Long mechanicId,
		Instant intakeDate) {
}
