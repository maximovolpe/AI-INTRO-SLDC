package com.epam.carrepair.service.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.epam.carrepair.domain.workorder.WorkOrderStatus;

/**
 * The detail of an order for ADMIN and the assigned MECHANIC: the fields of {@link StaffWorkOrderResponse} plus the
 * line items (oldest first) and the outstanding balance (total minus payments; negative when overpaid).
 */
public record StaffWorkOrderDetailResponse(
		Long id,
		WorkOrderStatus status,
		String complaint,
		Instant intakeDate,
		WorkOrderCustomerSummary customer,
		WorkOrderVehicleSummary vehicle,
		WorkOrderEmployeeSummary advisor,
		WorkOrderEmployeeSummary mechanic,
		String diagnosticNotes,
		List<LineItemResponse> lineItems,
		BigDecimal total,
		BigDecimal outstandingBalance,
		Instant startedAt,
		Instant readyAt,
		Instant createdAt) implements WorkOrderDetailResponse {
}
