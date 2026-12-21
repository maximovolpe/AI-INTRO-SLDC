package com.epam.carrepair.service.dto;

import java.math.BigDecimal;
import java.time.Instant;

import com.epam.carrepair.domain.workorder.WorkOrderStatus;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A work order as returned to a caller. There is one record per audience and each declares exactly the fields that
 * audience may see, so a variant cannot leak a field by someone forgetting to null it: {@link StaffWorkOrderResponse}
 * (ADMIN and MECHANIC) carries the diagnostic notes, {@link CustomerWorkOrderResponse} has no such component and the
 * field is absent from its JSON. The hierarchy is sealed, so a new variant must be added here deliberately.
 */
@Schema(description = "A work order. ADMIN and MECHANIC receive StaffWorkOrderResponse; CUSTOMER receives "
		+ "CustomerWorkOrderResponse, which has no diagnosticNotes.",
		oneOf = {StaffWorkOrderResponse.class, CustomerWorkOrderResponse.class})
public sealed interface WorkOrderResponse permits StaffWorkOrderResponse, CustomerWorkOrderResponse {

	Long id();

	WorkOrderStatus status();

	String complaint();

	Instant intakeDate();

	WorkOrderCustomerSummary customer();

	WorkOrderVehicleSummary vehicle();

	BigDecimal total();

	Instant startedAt();

	Instant readyAt();

	Instant createdAt();

}
