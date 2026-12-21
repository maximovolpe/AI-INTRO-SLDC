package com.epam.carrepair.service.dto;

import java.time.Instant;

import com.epam.carrepair.domain.workorder.WorkOrderStatus;

/**
 * The optional filters of the work order list; {@code null} means "no filter". {@code from} and {@code to} bound the
 * intake date and are both inclusive. A filter can only narrow what the caller may see: it is combined with the
 * caller's visibility, never replaces it.
 */
public record WorkOrderFilter(WorkOrderStatus status, Instant from, Instant to, Long mechanicId, Long vehicleId,
		Long customerId) {

	public static WorkOrderFilter none() {
		return new WorkOrderFilter(null, null, null, null, null, null);
	}

}
