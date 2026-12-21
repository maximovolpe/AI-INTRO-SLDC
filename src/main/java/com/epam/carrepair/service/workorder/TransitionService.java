package com.epam.carrepair.service.workorder;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.domain.money.OrderTotalCalculator;
import com.epam.carrepair.domain.workorder.PreconditionFailedException;
import com.epam.carrepair.domain.workorder.TransitionKind;
import com.epam.carrepair.domain.workorder.TransitionRequest;
import com.epam.carrepair.domain.workorder.TransitionRule;
import com.epam.carrepair.domain.workorder.WorkOrderStateMachine;
import com.epam.carrepair.domain.workorder.WorkOrderStatus;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.repository.PaymentRepository;
import com.epam.carrepair.repository.WorkOrderRepository;
import com.epam.carrepair.service.CurrentActor;
import com.epam.carrepair.service.InvalidRequestException;
import com.epam.carrepair.service.ResourceNotFoundException;
import com.epam.carrepair.service.audit.AuditAction;
import com.epam.carrepair.service.audit.AuditRecord;
import com.epam.carrepair.service.audit.AuditService;
import com.epam.carrepair.service.dto.AllowedTransitionResponse;
import com.epam.carrepair.service.dto.TransitionRequestDto;
import com.epam.carrepair.service.dto.WorkOrderDetailResponse;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Moves a work order along its lifecycle (forward, cancel, hold and resume, rollback) and tells a caller which moves are
 * open to them. This class gathers the facts and does the bookkeeping; every rule about <em>whether</em> a move is
 * allowed (edge, role, reason, balance, payments, mechanic, complaint) is {@link WorkOrderStateMachine}'s, and
 * {@link #allowed} asks the very same {@code validate} so the two can never disagree.
 * <ul>
 * <li><b>Order of checks.</b> The order is loaded through {@link WorkOrderService#loadForUpdate} (pessimistic write lock,
 * so a transition and a payment or a line item change on one order run one after the other; unknown id is 404 for an
 * ADMIN and the uniform 403 for anyone else), then {@code assertCanModify} (a CUSTOMER and a MECHANIC who is not
 * assigned are refused with the same 403), then the state machine: no such edge 409, role may not take it 403, reason
 * missing 400, data guard failed 409. Nothing is written when any of them fails.</li>
 * <li><b>Facts.</b> The outstanding balance ({@link OrderTotalCalculator#outstanding} over the payment sum, negative when
 * overpaid), whether a payment exists, whether an active mechanic is assigned and whether the complaint is not blank,
 * all read while the lock is held.</li>
 * <li><b>Audit.</b> Exactly one entry per successful move in the same transaction: {@code STATUS_CANCEL} for a
 * cancellation, {@code STATUS_ROLLBACK} for a rollback, {@code STATUS_CHANGE} for the rest; entity type
 * {@code WORK_ORDER}, old and new value the status names, the reason as given (stripped). A failed audit write rolls
 * the status change back.</li>
 * <li><b>Time stamps</b> (from the {@link Clock}). {@code startedAt} is set on the first entry to InProgress and kept
 * afterwards (resuming from OnHold or rolling Ready back to InProgress does not move it); rolling InProgress back to
 * WorkOrder clears it, because the order has not started any more. {@code readyAt} is set when the order becomes Ready
 * from InProgress and cleared when Ready is rolled back to InProgress; rolling Paid back to Ready keeps it, as the order
 * never stopped being ready. The audit log keeps the time of every move whatever happens to these two.</li>
 * <li><b>Version.</b> The status change dirties the order row, so Hibernate moves its version once per transition.</li>
 * </ul>
 * Recorded payments and line items follow the status through {@code isPaymentEditable} and {@code isLineItemEditable}:
 * there is no second definition of those windows here.
 */
@Service
@Transactional
@RequiredArgsConstructor
public class TransitionService {

	private static final Logger LOG = LoggerFactory.getLogger(TransitionService.class);

	/** Stand-in reason used to ask the state machine about an edge before the user has written one. */
	private static final String PLACEHOLDER_REASON = "placeholder";

	private final WorkOrderService workOrderService;
	private final WorkOrderAccessPolicy policy;
	private final WorkOrderStateMachine stateMachine;
	private final WorkOrderDetailAssembler detail;
	private final WorkOrderRepository workOrders;
	private final PaymentRepository payments;
	private final AuditService audit;
	private final CurrentActor actor;
	private final Clock clock;

	/** Moves the order to the requested status, or fails without changing or auditing anything. */
	public WorkOrderDetailResponse transition(Long orderId, TransitionRequestDto request) {
		WorkOrder order = workOrderService.loadForUpdate(orderId);
		policy.assertCanModify(order);
		if (request == null || request.to() == null) {
			throw new InvalidRequestException("to", "The target status is required.");
		}
		String reason = cleanReason(request.reason());
		WorkOrderStatus from = order.getStatus();

		TransitionRule rule = stateMachine.validate(factsFor(order, request.to(), actor.role(), reason));

		order.setStatus(rule.to());
		stampTimes(order, rule);
		// Flushed so the version moves and any constraint failure surfaces before the audit entry is written.
		workOrders.flush();
		audit.record(AuditService.WORK_ORDER, orderId, actionFor(rule.kind()), from.name(), rule.to().name(), reason);
		LOG.info("Work order {} moved from {} to {} by edge {}", orderId, from, rule.to(), rule.id());
		return detail.assemble(order);
	}

	/**
	 * The moves the caller's role could take from the order's current status, each judged with the order's real facts
	 * and a placeholder reason, so a move whose data guard fails is listed with its {@code blockedReason}. A CUSTOMER
	 * who may see the order gets an empty list (no role of theirs has an edge); a MECHANIC gets the moves of their role
	 * on an order assigned to them only. The set is bounded by the 13 edges of the state machine, so it is not paged.
	 */
	@Transactional(readOnly = true)
	public List<AllowedTransitionResponse> allowed(Long orderId) {
		Role role = actor.role();
		WorkOrder order = workOrders.findById(orderId)
				.orElseThrow(() -> role == Role.ADMIN ? ResourceNotFoundException.of("Work order", orderId) : WorkOrderAccessPolicy.denied());
		policy.assertCanRead(order);
		return stateMachine.rulesFrom(order.getStatus(), role).stream()
				.map(rule -> describe(order, rule, role))
				.toList();
	}

	private AllowedTransitionResponse describe(WorkOrder order, TransitionRule rule, Role role) {
		String blockedReason = null;
		try {
			stateMachine.validate(factsFor(order, rule.to(), role, PLACEHOLDER_REASON));
		} catch (PreconditionFailedException e) {
			blockedReason = e.getMessage();
		}
		return new AllowedTransitionResponse(rule.to(), rule.kind(), rule.reasonRequired(), blockedReason);
	}

	/** The request the state machine judges, with the facts read from the database for this order. */
	private TransitionRequest factsFor(WorkOrder order, WorkOrderStatus to, Role role, String reason) {
		Long id = order.getId();
		BigDecimal outstanding = OrderTotalCalculator.outstanding(order.getTotal(), List.of(payments.sumAmountByWorkOrderId(id)));
		Employee mechanic = order.getMechanic();
		boolean mechanicAssigned = mechanic != null && mechanic.isActive();
		boolean complaintPresent = order.getComplaint() != null && !order.getComplaint().isBlank();
		return new TransitionRequest(order.getStatus(), to, role, reason, outstanding, mechanicAssigned, complaintPresent,
				payments.existsByWorkOrderId(id));
	}

	private void stampTimes(WorkOrder order, TransitionRule rule) {
		WorkOrderStatus from = rule.from();
		WorkOrderStatus to = rule.to();
		if (to == WorkOrderStatus.IN_PROGRESS && order.getStartedAt() == null) {
			order.setStartedAt(clock.instant());
		}
		if (to == WorkOrderStatus.READY && from == WorkOrderStatus.IN_PROGRESS) {
			order.setReadyAt(clock.instant());
		}
		if (rule.kind() == TransitionKind.ROLLBACK && from == WorkOrderStatus.READY) {
			order.setReadyAt(null);
		}
		if (rule.kind() == TransitionKind.ROLLBACK && from == WorkOrderStatus.IN_PROGRESS) {
			order.setStartedAt(null);
		}
	}

	private static AuditAction actionFor(TransitionKind kind) {
		return switch (kind) {
			case CANCEL -> AuditAction.STATUS_CANCEL;
			case ROLLBACK -> AuditAction.STATUS_ROLLBACK;
			case FORWARD, HOLD, RESUME -> AuditAction.STATUS_CHANGE;
		};
	}

	/** Stripped; blank means none (the state machine decides whether one is required). The audit column is the cap. */
	private static String cleanReason(String reason) {
		if (reason == null || reason.isBlank()) {
			return null;
		}
		String stripped = reason.strip();
		if (stripped.length() > AuditRecord.MAX_REASON_LENGTH) {
			throw new InvalidRequestException("reason", "The reason must be at most " + AuditRecord.MAX_REASON_LENGTH + " characters.");
		}
		return stripped;
	}

}
