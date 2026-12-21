package com.epam.carrepair.service.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.epam.carrepair.domain.workorder.WorkOrderStatus;

/**
 * The detail of an order for the customer it was placed under: the fields of {@link CustomerWorkOrderResponse} plus the
 * line items and the outstanding balance. No diagnostic notes, no employee ids.
 */
public record CustomerWorkOrderDetailResponse(
		Long id,
		WorkOrderStatus status,
		String complaint,
		Instant intakeDate,
		WorkOrderCustomerSummary customer,
		WorkOrderVehicleSummary vehicle,
		String advisorName,
		String mechanicName,
		List<CustomerLineItemResponse> lineItems,
		BigDecimal total,
		BigDecimal outstandingBalance,
		Instant startedAt,
		Instant readyAt,
		Instant createdAt) implements WorkOrderDetailResponse {
}
