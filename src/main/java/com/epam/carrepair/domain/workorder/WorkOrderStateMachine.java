package com.epam.carrepair.domain.workorder;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import com.epam.carrepair.domain.Role;

import static com.epam.carrepair.domain.Role.ADMIN;
import static com.epam.carrepair.domain.Role.MECHANIC;
import static com.epam.carrepair.domain.workorder.WorkOrderStatus.APPOINTMENT;
import static com.epam.carrepair.domain.workorder.WorkOrderStatus.CANCELLED;
import static com.epam.carrepair.domain.workorder.WorkOrderStatus.CLOSED;
import static com.epam.carrepair.domain.workorder.WorkOrderStatus.IN_PROGRESS;
import static com.epam.carrepair.domain.workorder.WorkOrderStatus.ON_HOLD;
import static com.epam.carrepair.domain.workorder.WorkOrderStatus.PAID;
import static com.epam.carrepair.domain.workorder.WorkOrderStatus.READY;
import static com.epam.carrepair.domain.workorder.WorkOrderStatus.WORK_ORDER;

/**
 * The single place that decides whether a work order may change status.
 * <p>
 * Validation order: the edge exists ({@link IllegalTransitionException}), the role may take it
 * ({@link TransitionForbiddenException}), a required reason is present ({@link MissingReasonException}), the data
 * guard holds ({@link PreconditionFailedException}). The machine holds no state and never touches a database.
 * <p>
 * Edges: forward E1-E5, cancellations E6-E7, hold and resume E8-E9, rollbacks R1-R4 (13 in total).
 */
public final class WorkOrderStateMachine {

	private static final Set<Role> ADMIN_ONLY = Set.of(ADMIN);

	private static final Set<Role> ADMIN_OR_MECHANIC = Set.of(ADMIN, MECHANIC);

	private static final Predicate<TransitionRequest> MECHANIC_AND_COMPLAINT_PRESENT =
			request -> request.mechanicAssigned() && request.complaintPresent();

	private static final Predicate<TransitionRequest> NO_PAYMENTS_RECORDED = request -> !request.hasPayments();

	private static final Predicate<TransitionRequest> BALANCE_IS_ZERO = request ->
			request.outstandingBalance() != null && request.outstandingBalance().compareTo(BigDecimal.ZERO) == 0;

	private static final String ROLLBACK_DESCRIPTION_SUFFIX =
			": ADMIN only, reason mandatory; recorded payments do not block it.";

	private static final List<TransitionRule> RULES = List.of(
			new TransitionRule("E1", APPOINTMENT, WORK_ORDER, TransitionKind.FORWARD, ADMIN_ONLY, false,
					MECHANIC_AND_COMPLAINT_PRESENT,
					"An active mechanic must be assigned and a complaint recorded before the work order is opened",
					"Appointment to WorkOrder: ADMIN only, an active mechanic must be assigned and the complaint must not be blank."),
			TransitionRule.unguarded("E2", WORK_ORDER, IN_PROGRESS, TransitionKind.FORWARD, ADMIN_OR_MECHANIC, false,
					"WorkOrder to InProgress: ADMIN or MECHANIC; work starts."),
			TransitionRule.unguarded("E3", IN_PROGRESS, READY, TransitionKind.FORWARD, ADMIN_OR_MECHANIC, false,
					"InProgress to Ready: ADMIN or MECHANIC; work is finished and prices freeze."),
			new TransitionRule("E4", READY, PAID, TransitionKind.FORWARD, ADMIN_ONLY, false,
					BALANCE_IS_ZERO, "The outstanding balance must be exactly zero before the order is marked paid",
					"Ready to Paid: ADMIN only, outstanding balance must be exactly zero (unpaid and overpaid are rejected)."),
			TransitionRule.unguarded("E5", PAID, CLOSED, TransitionKind.FORWARD, ADMIN_ONLY, false,
					"Paid to Closed: ADMIN only; the order becomes terminal."),
			new TransitionRule("E6", APPOINTMENT, CANCELLED, TransitionKind.CANCEL, ADMIN_ONLY, true,
					NO_PAYMENTS_RECORDED, "A work order with recorded payments cannot be cancelled",
					"Appointment to Cancelled: ADMIN only, reason mandatory, rejected while payments are recorded."),
			new TransitionRule("E7", WORK_ORDER, CANCELLED, TransitionKind.CANCEL, ADMIN_ONLY, true,
					NO_PAYMENTS_RECORDED, "A work order with recorded payments cannot be cancelled",
					"WorkOrder to Cancelled: ADMIN only, reason mandatory, rejected while payments are recorded."),
			TransitionRule.unguarded("E8", IN_PROGRESS, ON_HOLD, TransitionKind.HOLD, ADMIN_OR_MECHANIC, false,
					"InProgress to OnHold: ADMIN or MECHANIC; work is paused."),
			TransitionRule.unguarded("E9", ON_HOLD, IN_PROGRESS, TransitionKind.RESUME, ADMIN_OR_MECHANIC, false,
					"OnHold to InProgress: ADMIN or MECHANIC; work resumes."),
			TransitionRule.unguarded("R1", WORK_ORDER, APPOINTMENT, TransitionKind.ROLLBACK, ADMIN_ONLY, true,
					"Rollback WorkOrder to Appointment" + ROLLBACK_DESCRIPTION_SUFFIX),
			TransitionRule.unguarded("R2", IN_PROGRESS, WORK_ORDER, TransitionKind.ROLLBACK, ADMIN_ONLY, true,
					"Rollback InProgress to WorkOrder" + ROLLBACK_DESCRIPTION_SUFFIX),
			TransitionRule.unguarded("R3", READY, IN_PROGRESS, TransitionKind.ROLLBACK, ADMIN_ONLY, true,
					"Rollback Ready to InProgress" + ROLLBACK_DESCRIPTION_SUFFIX),
			TransitionRule.unguarded("R4", PAID, READY, TransitionKind.ROLLBACK, ADMIN_ONLY, true,
					"Rollback Paid to Ready" + ROLLBACK_DESCRIPTION_SUFFIX));

	/**
	 * Every edge of the state machine, in documentation order.
	 */
	public List<TransitionRule> rules() {
		return RULES;
	}

	/**
	 * Judges a transition request.
	 *
	 * @return the matched rule when the transition is allowed
	 * @throws IllegalTransitionException   when no edge connects the two statuses (409)
	 * @throws TransitionForbiddenException when the actor's role may not take the edge (403)
	 * @throws MissingReasonException       when the edge needs a reason and none was given (400)
	 * @throws PreconditionFailedException  when a data guard of the edge does not hold (409)
	 */
	public TransitionRule validate(TransitionRequest request) {
		TransitionRule rule = RULES.stream()
				.filter(candidate -> candidate.connects(request.from(), request.to()))
				.findFirst()
				.orElseThrow(() -> new IllegalTransitionException(
						"No transition from " + request.from() + " to " + request.to()));
		if (!rule.allowedRoles().contains(request.actorRole())) {
			throw new TransitionForbiddenException(
					"Role " + request.actorRole() + " may not take transition " + rule.id());
		}
		if (rule.reasonRequired() && (request.reason() == null || request.reason().isBlank())) {
			throw new MissingReasonException("Transition " + rule.id() + " requires a reason");
		}
		if (!rule.precondition().test(request)) {
			throw new PreconditionFailedException(rule.preconditionMessage());
		}
		return rule;
	}

	/**
	 * Target statuses the role may move to from the given status, judged by edge and role only; data guards and
	 * reasons are not evaluated.
	 */
	public Set<WorkOrderStatus> allowedTransitions(WorkOrderStatus status, Role role) {
		EnumSet<WorkOrderStatus> targets = EnumSet.noneOf(WorkOrderStatus.class);
		RULES.stream()
				.filter(rule -> rule.from() == status && rule.allowedRoles().contains(role))
				.forEach(rule -> targets.add(rule.to()));
		return Set.copyOf(targets);
	}

	/**
	 * The edges a role may take out of a status, in documentation order, judged by edge and role only (data guards and
	 * reasons are not evaluated). Callers that want to show which of them is blocked right now run each rule through
	 * {@link #validate}, so the answer comes from the same code as the real transition.
	 */
	public List<TransitionRule> rulesFrom(WorkOrderStatus status, Role role) {
		return RULES.stream()
				.filter(rule -> rule.from() == status && rule.allowedRoles().contains(role))
				.toList();
	}

	/**
	 * Line items and prices may change only before the order is Ready.
	 */
	public boolean isLineItemEditable(WorkOrderStatus status) {
		return status == APPOINTMENT || status == WORK_ORDER || status == IN_PROGRESS || status == ON_HOLD;
	}

	/**
	 * Who may touch line items in which status (Assumption 12): ADMIN while {@link #isLineItemEditable} holds; the
	 * assigned MECHANIC only while the work is being done (InProgress or OnHold), not while the order is still only
	 * opened; CUSTOMER never. Whether the mechanic is the assigned one is an object-level fact for the caller.
	 */
	public boolean isLineItemEditableBy(Role role, WorkOrderStatus status) {
		return switch (role) {
			case ADMIN -> isLineItemEditable(status);
			case MECHANIC -> status == IN_PROGRESS || status == ON_HOLD;
			case CUSTOMER -> false;
		};
	}

	/**
	 * Payments are recorded, corrected and removed only while the order is Ready: before it the work (and so the total)
	 * is not final, and from Paid on the money is settled (Assumption 10).
	 */
	public boolean isPaymentEditable(WorkOrderStatus status) {
		return status == READY;
	}

	/**
	 * The complaint and the assigned mechanic of an order may change until it is Ready; from Ready on (and in the
	 * terminal statuses) the order is frozen. Kept apart from {@link #isLineItemEditable} so the two windows can differ.
	 */
	public boolean isDetailEditable(WorkOrderStatus status) {
		return status == APPOINTMENT || status == WORK_ORDER || status == IN_PROGRESS || status == ON_HOLD;
	}

	/**
	 * Who may record diagnostics (diagnostic notes, new photos) in which status (Assumption 12): ADMIN and the assigned
	 * MECHANIC in any non-terminal status before Paid, so Ready is still open (findings can be written up after the work
	 * is finished) while Paid, Closed and Cancelled are not; CUSTOMER never. Whether the mechanic is the assigned one is
	 * an object-level fact for the caller.
	 */
	public boolean isDiagnosticsEditableBy(Role role, WorkOrderStatus status) {
		boolean open = status == APPOINTMENT || status == WORK_ORDER || status == IN_PROGRESS || status == ON_HOLD
				|| status == READY;
		return switch (role) {
			case ADMIN, MECHANIC -> open;
			case CUSTOMER -> false;
		};
	}

}
