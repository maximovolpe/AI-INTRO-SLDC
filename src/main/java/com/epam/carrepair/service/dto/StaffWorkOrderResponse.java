package com.epam.carrepair.service.dto;

import java.math.BigDecimal;
import java.time.Instant;

import com.epam.carrepair.domain.workorder.WorkOrderStatus;

/**
 * The work order as ADMIN and the assigned MECHANIC see it: customer name, vehicle summary, advisor, mechanic and the
 * diagnostic notes. {@code mechanic} is null while no mechanic is assigned.
 */
public record StaffWorkOrderResponse(
		Long id,
		WorkOrderStatus status,
		String complaint,
		Instant intakeDate,
		WorkOrderCustomerSummary customer,
		WorkOrderVehicleSummary vehicle,
		WorkOrderEmployeeSummary advisor,
		WorkOrderEmployeeSummary mechanic,
		String diagnosticNotes,
		BigDecimal total,
		Instant startedAt,
		Instant readyAt,
		Instant createdAt) implements WorkOrderResponse {
}
