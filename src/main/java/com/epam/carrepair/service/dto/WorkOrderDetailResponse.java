package com.epam.carrepair.service.dto;

import java.math.BigDecimal;
import java.time.Instant;

import com.epam.carrepair.domain.workorder.WorkOrderStatus;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A single work order with its line items and balance, as returned by the order endpoints that name one order. It
 * mirrors {@link WorkOrderResponse} (the list item) and adds what a list must not carry: the line items are a lazy
 * collection and the balance needs a payment sum, so a page of orders would cost extra queries per row. Two records
 * again, one per audience, so a variant cannot leak what it has no component for.
 */
@Schema(description = "A work order with its line items and outstanding balance. ADMIN and MECHANIC receive "
		+ "StaffWorkOrderDetailResponse; CUSTOMER receives CustomerWorkOrderDetailResponse, which has no diagnosticNotes.",
		oneOf = {StaffWorkOrderDetailResponse.class, CustomerWorkOrderDetailResponse.class})
public sealed interface WorkOrderDetailResponse permits StaffWorkOrderDetailResponse, CustomerWorkOrderDetailResponse {

	Long id();

	WorkOrderStatus status();

	String complaint();

	Instant intakeDate();

	WorkOrderCustomerSummary customer();

	WorkOrderVehicleSummary vehicle();

	BigDecimal total();

	BigDecimal outstandingBalance();

	Instant startedAt();

	Instant readyAt();

	Instant createdAt();

}
