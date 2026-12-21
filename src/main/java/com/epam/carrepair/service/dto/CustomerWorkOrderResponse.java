package com.epam.carrepair.service.dto;

import java.math.BigDecimal;
import java.time.Instant;

import com.epam.carrepair.domain.workorder.WorkOrderStatus;

/**
 * The work order as the customer it was placed under sees it. It deliberately has no component for the diagnostic
 * notes (and, in later increments, photos), and shows employees by name only.
 */
public record CustomerWorkOrderResponse(
		Long id,
		WorkOrderStatus status,
		String complaint,
		Instant intakeDate,
		WorkOrderCustomerSummary customer,
		WorkOrderVehicleSummary vehicle,
		String advisorName,
		String mechanicName,
		BigDecimal total,
		Instant startedAt,
		Instant readyAt,
		Instant createdAt) implements WorkOrderResponse {
}
