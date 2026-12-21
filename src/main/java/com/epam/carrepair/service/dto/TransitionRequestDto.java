package com.epam.carrepair.service.dto;

import com.epam.carrepair.domain.workorder.WorkOrderStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/work-orders/{id}/transitions}. The same shape serves forward moves, cancellation, hold and
 * resume and rollbacks: the edge is found from the order's current status and {@code to}, and the state machine decides
 * whether it exists, whether the caller's role may take it and whether it needs a reason.
 *
 * @param to     the status to move to, for example {@code READY}
 * @param reason mandatory for a cancellation and for a rollback (the state machine says so, 400 otherwise); optional
 *               elsewhere and then stored with the audit entry when given; at most 1000 characters (the audit column)
 */
public record TransitionRequestDto(
		@NotNull WorkOrderStatus to,
		@Size(max = 1000) String reason) {
}
