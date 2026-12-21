package com.epam.carrepair.domain.workorder;

import java.math.BigDecimal;

import com.epam.carrepair.domain.Role;

/**
 * A requested status change together with the facts the state machine needs to judge it. Services collect the facts;
 * the machine never reads them from a database.
 *
 * @param from               current status
 * @param to                 requested status
 * @param actorRole          role of the caller
 * @param reason             free-text reason; may be null where the edge does not require one
 * @param outstandingBalance total minus recorded payments; may be null where the edge does not look at it
 * @param mechanicAssigned   whether an active mechanic is assigned to the order
 * @param complaintPresent   whether the order has a non-blank complaint (needed to open it, Assumption 7)
 * @param hasPayments        whether at least one payment is recorded for the order
 */
public record TransitionRequest(
		WorkOrderStatus from,
		WorkOrderStatus to,
		Role actorRole,
		String reason,
		BigDecimal outstandingBalance,
		boolean mechanicAssigned,
		boolean complaintPresent,
		boolean hasPayments) {

	public TransitionRequest {
		if (from == null) {
			throw new IllegalArgumentException("Current status must not be null");
		}
		if (to == null) {
			throw new IllegalArgumentException("Target status must not be null");
		}
		if (actorRole == null) {
			throw new IllegalArgumentException("Actor role must not be null");
		}
	}

}
