package com.epam.carrepair.service.workorder;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.Optional;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.domain.money.Money;
import com.epam.carrepair.domain.money.OrderTotalCalculator;
import com.epam.carrepair.domain.money.PaymentRules;
import com.epam.carrepair.domain.workorder.WorkOrderStateMachine;
import com.epam.carrepair.entity.Payment;
import com.epam.carrepair.entity.UserAccount;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.repository.PaymentRepository;
import com.epam.carrepair.repository.UserAccountRepository;
import com.epam.carrepair.repository.WorkOrderRepository;
import com.epam.carrepair.service.ConflictException;
import com.epam.carrepair.service.CurrentActor;
import com.epam.carrepair.service.InvalidRequestException;
import com.epam.carrepair.service.ResourceNotFoundException;
import com.epam.carrepair.service.audit.AuditAction;
import com.epam.carrepair.service.audit.AuditRecord;
import com.epam.carrepair.service.audit.AuditService;
import com.epam.carrepair.service.dto.CustomerPaymentResponse;
import com.epam.carrepair.service.dto.PageResponse;
import com.epam.carrepair.service.dto.PaymentChangeResponse;
import com.epam.carrepair.service.dto.PaymentRequest;
import com.epam.carrepair.service.dto.PaymentResponse;
import com.epam.carrepair.service.dto.StaffPaymentResponse;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Recording, correcting, removing and listing the payments of a work order (Assumption 10). Rules kept here:
 * <ul>
 * <li><b>Who and when.</b> Recording, changing and removing are ADMIN only and only while the order is Ready
 * ({@link WorkOrderStateMachine#isPaymentEditable}); anyone else gets 403, and an ADMIN on an order in another status
 * gets 409. Listing is for an ADMIN and for the customer the order was placed under; a MECHANIC never sees payments
 * (403, whether or not the order exists).</li>
 * <li><b>Locking.</b> Every write loads the order through {@link WorkOrderService#loadForUpdate} (pessimistic write
 * lock), because a payment insert does not touch the order row: two simultaneous payments run one after the other, and
 * the second one checks the balance against the first one's committed payment. The order's version moves on every
 * change (see {@link #bumpVersion}) so a reader that cached the order or its balance can tell it is stale.</li>
 * <li><b>Amounts.</b> The amount is above zero with at most two decimals and at most ten integer digits (400 otherwise,
 * nothing is rounded). A new payment may not exceed the outstanding balance; a changed one must be lower than before or
 * fit the total minus the other payments; removing is always accepted (409 only for the status). The arithmetic is
 * {@link PaymentRules} and {@link OrderTotalCalculator}, not done here. An update to the same amount changes nothing:
 * no new version and no audit entry.</li>
 * <li><b>Audit.</b> {@code PAYMENT_RECORDED}, {@code PAYMENT_UPDATED} and {@code PAYMENT_DELETED}, entity type
 * {@code WORK_ORDER} with the order id, in the same transaction. The values are {@code payment=<id> amount=<amount>}
 * (old and new for an update, the removed payment as old value for a delete); a delete carries the user's reason.</li>
 * <li><b>Reason of a delete.</b> Required, stripped, at most {@value AuditRecord#MAX_REASON_LENGTH} characters (the size
 * of the audit column, so it is stored whole and never cut); blank or longer is 400.</li>
 * <li><b>Who recorded it.</b> {@code payment.recorded_by} is the caller's account; it never changes afterwards.</li>
 * <li>A payment id that belongs to another order is 404, as an unknown one: lookups are scoped to the order.</li>
 * </ul>
 * Moving the order to Paid is the transition's business, not this service's.
 */
@Service
@Transactional
@RequiredArgsConstructor
public class PaymentService {

	private static final Logger LOG = LoggerFactory.getLogger(PaymentService.class);

	private final WorkOrderService workOrderService;
	private final WorkOrderAccessPolicy policy;
	private final WorkOrderStateMachine stateMachine;
	private final WorkOrderDetailAssembler detail;
	private final WorkOrderRepository workOrders;
	private final PaymentRepository payments;
	private final UserAccountRepository accounts;
	private final AuditService audit;
	private final CurrentActor actor;
	private final Clock clock;
	private final EntityManager entityManager;

	/** Records a payment of the requested amount; it must not exceed the outstanding balance. */
	public PaymentChangeResponse record(Long orderId, PaymentRequest request) {
		WorkOrder order = loadForPaymentChange(orderId);
		BigDecimal amount = validAmount(request == null ? null : request.amount());
		UserAccount recorder = recordingAccount();
		BigDecimal paid = payments.sumAmountByWorkOrderId(orderId);
		if (!PaymentRules.canRecord(order.getTotal(), paid, amount)) {
			throw new ConflictException("A payment of " + amount.toPlainString() + " exceeds the outstanding balance of "
					+ OrderTotalCalculator.outstanding(order.getTotal(), List.of(paid)).toPlainString() + ".");
		}
		Payment payment = payments.saveAndFlush(new Payment(order, amount, clock.instant(), recorder));
		audit.record(AuditService.WORK_ORDER, orderId, AuditAction.PAYMENT_RECORDED, null, describe(payment), null);
		bumpVersion(order);
		LOG.info("Payment {} recorded on work order {}", payment.getId(), orderId);
		return new PaymentChangeResponse(staff(payment), detail.assemble(order));
	}

	/**
	 * Replaces the amount of a payment: lower than before is always accepted, a higher amount only while the order stays
	 * within its total.
	 */
	public PaymentChangeResponse update(Long orderId, Long paymentId, PaymentRequest request) {
		WorkOrder order = loadForPaymentChange(orderId);
		BigDecimal amount = validAmount(request == null ? null : request.amount());
		Payment payment = findPayment(orderId, paymentId);
		if (payment.getAmount().compareTo(amount) == 0) {
			LOG.debug("Payment {} of work order {} unchanged", paymentId, orderId);
			return new PaymentChangeResponse(staff(payment), detail.assemble(order));
		}
		BigDecimal paid = payments.sumAmountByWorkOrderId(orderId);
		if (!PaymentRules.canChange(order.getTotal(), paid, payment.getAmount(), amount)) {
			throw new ConflictException("Changing the payment to " + amount.toPlainString()
					+ " would exceed the order total of " + order.getTotal().toPlainString() + " together with its other payments.");
		}
		String before = describe(payment);
		payment.setAmount(amount);
		payments.flush();
		audit.record(AuditService.WORK_ORDER, orderId, AuditAction.PAYMENT_UPDATED, before, describe(payment), null);
		bumpVersion(order);
		LOG.info("Payment {} of work order {} changed", paymentId, orderId);
		return new PaymentChangeResponse(staff(payment), detail.assemble(order));
	}

	/** Removes a payment. The reason is mandatory and goes into the audit entry. */
	public PaymentChangeResponse delete(Long orderId, Long paymentId, String reason) {
		WorkOrder order = loadForPaymentChange(orderId);
		String cleanReason = validReason(reason);
		Payment payment = findPayment(orderId, paymentId);
		StaffPaymentResponse removed = staff(payment);
		String before = describe(payment);
		payments.delete(payment);
		payments.flush();
		audit.record(AuditService.WORK_ORDER, orderId, AuditAction.PAYMENT_DELETED, before, null, cleanReason);
		bumpVersion(order);
		LOG.info("Payment {} removed from work order {}", paymentId, orderId);
		return new PaymentChangeResponse(removed, detail.assemble(order));
	}

	/**
	 * A page of the order's payments, newest first unless sorted otherwise. ADMIN for any order (404 when unknown); the
	 * customer the order was placed under; a MECHANIC never. Anyone else gets the same 403 for an unknown order as for
	 * one they may not see.
	 */
	@Transactional(readOnly = true)
	public PageResponse<PaymentResponse> list(Long orderId, Pageable pageable) {
		Role role = actor.role();
		if (role == Role.MECHANIC) {
			throw WorkOrderAccessPolicy.denied();
		}
		WorkOrder order = workOrders.findById(orderId)
				.orElseThrow(() -> role == Role.ADMIN ? ResourceNotFoundException.of("Work order", orderId) : WorkOrderAccessPolicy.denied());
		policy.assertCanRead(order);
		Page<Payment> page = payments.findByWorkOrderId(orderId, withStableTail(pageable));
		return PageResponse.from(page, payment -> role == Role.ADMIN ? staff(payment) : customer(payment));
	}

	/**
	 * Locks the order and decides whether this caller may change its payments now, before anything else is looked at:
	 * read access (404 or the uniform 403), then ADMIN only, then the Ready window.
	 */
	private WorkOrder loadForPaymentChange(Long orderId) {
		WorkOrder order = workOrderService.loadForUpdate(orderId);
		policy.assertCanModify(order);
		if (actor.role() != Role.ADMIN) {
			throw WorkOrderAccessPolicy.denied();
		}
		if (!stateMachine.isPaymentEditable(order.getStatus())) {
			throw new ConflictException("Work order " + orderId + " is " + order.getStatus()
					+ "; payments can only be recorded, changed or removed while it is READY.");
		}
		return order;
	}

	private Payment findPayment(Long orderId, Long paymentId) {
		return payments.findByIdAndWorkOrderId(paymentId, orderId)
				.orElseThrow(() -> ResourceNotFoundException.of("Payment", paymentId));
	}

	private UserAccount recordingAccount() {
		Long accountId = actor.accountId();
		return (accountId == null ? Optional.<UserAccount>empty() : accounts.findById(accountId))
				.orElseThrow(() -> new ConflictException("The signed-in account no longer exists, so it cannot record a payment."));
	}

	/** Moves the order's version although only its children changed; pessimistic because the row is already write-locked. */
	private void bumpVersion(WorkOrder order) {
		entityManager.lock(order, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
		entityManager.flush();
	}

	/**
	 * Checked before anything is rounded: a huge exponent must not reach {@code setScale}. Zero or less, more than two
	 * decimals and more than the column holds are refused.
	 */
	private static BigDecimal validAmount(BigDecimal amount) {
		if (amount == null) {
			throw new InvalidRequestException("amount", "An amount is required.");
		}
		if (amount.signum() <= 0) {
			throw new InvalidRequestException("amount", "The amount must be greater than zero.");
		}
		BigDecimal normalised = amount.stripTrailingZeros();
		if (normalised.scale() > Money.SCALE) {
			throw new InvalidRequestException("amount", "The amount must have at most two decimals.");
		}
		if (normalised.compareTo(PaymentRules.MAX_AMOUNT) > 0) {
			throw new InvalidRequestException("amount", "The amount must be at most " + PaymentRules.MAX_AMOUNT.toPlainString() + ".");
		}
		return Money.scale(amount);
	}

	private static String validReason(String reason) {
		if (reason == null || reason.isBlank()) {
			throw new InvalidRequestException("reason", "A reason is required to remove a payment.");
		}
		String stripped = reason.strip();
		if (stripped.length() > AuditRecord.MAX_REASON_LENGTH) {
			throw new InvalidRequestException("reason", "The reason must be at most " + AuditRecord.MAX_REASON_LENGTH + " characters.");
		}
		return stripped;
	}

	/** The audited fact only: which payment and how much, never an entity or a login. */
	private static String describe(Payment payment) {
		return "payment=" + payment.getId() + " amount=" + payment.getAmount().toPlainString();
	}

	private static StaffPaymentResponse staff(Payment payment) {
		return new StaffPaymentResponse(payment.getId(), payment.getAmount(), payment.getPaidAt(),
				payment.getRecordedBy().getUsername());
	}

	private static CustomerPaymentResponse customer(Payment payment) {
		return new CustomerPaymentResponse(payment.getId(), payment.getAmount(), payment.getPaidAt());
	}

	/** The id breaks ties, in the direction of the first sort order, so paging through equal times is stable. */
	private static Pageable withStableTail(Pageable pageable) {
		Sort sort = pageable.getSort();
		if (sort.isUnsorted() || sort.getOrderFor("id") != null) {
			return pageable;
		}
		Sort.Direction direction = sort.iterator().next().getDirection();
		return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sort.and(Sort.by(direction, "id")));
	}

}
