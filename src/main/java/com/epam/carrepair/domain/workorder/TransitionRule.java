package com.epam.carrepair.domain.workorder;

import java.util.Set;
import java.util.function.Predicate;

import com.epam.carrepair.domain.Role;

/**
 * One documented edge of the work order state machine.
 *
 * @param id                  stable edge id (E1..E9 for forward, cancel, hold and resume edges, R1..R4 for rollbacks)
 * @param from                status the edge leaves
 * @param to                  status the edge enters
 * @param kind                kind of edge, used to select the audit action
 * @param allowedRoles        roles that may take the edge
 * @param reasonRequired      whether a non-blank reason is mandatory
 * @param precondition        data guard evaluated last; {@code true} means the edge may be taken
 * @param preconditionMessage explanation used when the precondition does not hold
 * @param description         one-line documentation of the rule
 */
public record TransitionRule(
		String id,
		WorkOrderStatus from,
		WorkOrderStatus to,
		TransitionKind kind,
		Set<Role> allowedRoles,
		boolean reasonRequired,
		Predicate<TransitionRequest> precondition,
		String preconditionMessage,
		String description) {

	private static final Predicate<TransitionRequest> NO_PRECONDITION = request -> true;

	public TransitionRule {
		allowedRoles = Set.copyOf(allowedRoles);
	}

	/**
	 * Creates a rule without a data guard.
	 */
	public static TransitionRule unguarded(String id, WorkOrderStatus from, WorkOrderStatus to, TransitionKind kind,
			Set<Role> allowedRoles, boolean reasonRequired, String description) {
		return new TransitionRule(id, from, to, kind, allowedRoles, reasonRequired, NO_PRECONDITION, "", description);
	}

	public boolean connects(WorkOrderStatus source, WorkOrderStatus target) {
		return from == source && to == target;
	}

}
