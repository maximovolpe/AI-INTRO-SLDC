package com.epam.carrepair.service.dto;

import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code PUT /api/work-orders/{id}}; it replaces both fields. The customer and the vehicle are not part of
 * it: they cannot be changed, and a value sent for them is ignored.
 *
 * @param complaint  a blank value means none; an order that has left Appointment must keep a complaint
 * @param mechanicId {@code null} means unassigned; an order that has left Appointment must keep a mechanic, and a new
 *                   assignee must be an active mechanic
 */
public record WorkOrderUpdateRequest(
		@Size(max = 2000) String complaint,
		@Positive Long mechanicId) {
}
