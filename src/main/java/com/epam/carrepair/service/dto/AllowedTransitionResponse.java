package com.epam.carrepair.service.dto;

import com.epam.carrepair.domain.workorder.TransitionKind;
import com.epam.carrepair.domain.workorder.WorkOrderStatus;

/**
 * One move the caller's role may take from the order's current status. The edge exists and the role may take it;
 * {@code blockedReason} is set when a data guard of the state machine fails right now (for example a balance that is not
 * zero, a recorded payment, no assigned mechanic), so the client can show the move as unavailable and say why.
 *
 * @param to             target status
 * @param kind           forward, cancel, hold, resume or rollback
 * @param requiresReason whether the request must carry a non-blank reason
 * @param blockedReason  why the move would be refused now, {@code null} when it is possible
 */
public record AllowedTransitionResponse(
		WorkOrderStatus to,
		TransitionKind kind,
		boolean requiresReason,
		String blockedReason) {
}
