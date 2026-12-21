package com.epam.carrepair.service.workorder;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.domain.money.OrderTotalCalculator;
import com.epam.carrepair.domain.money.PricedLine;
import com.epam.carrepair.domain.workorder.WorkOrderStateMachine;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.LineItem;
import com.epam.carrepair.entity.Part;
import com.epam.carrepair.entity.RepairService;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.repository.EmployeeRepository;
import com.epam.carrepair.repository.LineItemRepository;
import com.epam.carrepair.repository.PartRepository;
import com.epam.carrepair.repository.RepairServiceRepository;
import com.epam.carrepair.service.ConflictException;
import com.epam.carrepair.service.CurrentActor;
import com.epam.carrepair.service.InvalidRequestException;
import com.epam.carrepair.service.ResourceNotFoundException;
import com.epam.carrepair.service.audit.AuditAction;
import com.epam.carrepair.service.audit.AuditService;
import com.epam.carrepair.service.dto.LineItemCreateRequest;
import com.epam.carrepair.service.dto.LineItemUpdateRequest;
import com.epam.carrepair.service.dto.WorkOrderDetailResponse;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Adding, changing and removing the line items of a work order, and keeping the stored total equal to the sum of its
 * lines. Rules kept here:
 * <ul>
 * <li><b>Locking.</b> Every call loads the order through {@link WorkOrderService#loadForUpdate} (pessimistic write
 * lock), so two simultaneous edits of one order run one after the other and the second recomputes from the first's
 * committed lines. The order's version moves on every change, also when the total stays the same.</li>
 * <li><b>Who and when.</b> ADMIN while the order is Appointment, WorkOrder, InProgress or OnHold (409 afterwards);
 * the assigned MECHANIC only in InProgress or OnHold, never with a {@code unitPrice}, and only naming themselves as
 * performer (403 otherwise); a CUSTOMER never. The access check runs first and every denial is the same 403, so
 * nothing is revealed about an order or line the caller may not touch.</li>
 * <li><b>Pricing.</b> A service line snapshots {@code repair_service.price} (flat per job, {@code standardHours} is
 * ignored) and counts whole jobs (default 1); a part line snapshots {@code part.sale_price} (never the purchase price)
 * and takes a quantity above zero with up to two decimals. Only ADMIN may override the unit price. An inactive
 * catalogue entry cannot be added. An update keeps the stored price unless ADMIN sends a new one.</li>
 * <li><b>Total.</b> Recomputed with {@link OrderTotalCalculator} from the lines in the database after every change,
 * never from a client value. A change that moves the total writes one {@code TOTAL_CHANGE} audit entry with the old and
 * the new total in the same transaction; a change that leaves it unchanged writes none. A total beyond the column size
 * is refused (400) and nothing is saved.</li>
 * <li><b>Performer.</b> Defaults to the caller's own employee; a supplied one must be an existing, active employee
 * (any role: an administrator may perform work too).</li>
 * <li>A line id that belongs to another order is 404, as an unknown one: lookups are scoped to the order.</li>
 * </ul>
 * The result is the order detail, so the caller gets the new lines and total in one answer.
 */
@Service
@Transactional
@RequiredArgsConstructor
public class LineItemService {

	/** The largest total the {@code NUMERIC(12,2)} column holds. */
	static final BigDecimal MAX_TOTAL = new BigDecimal("9999999999.99");

	private static final Logger LOG = LoggerFactory.getLogger(LineItemService.class);

	private final WorkOrderService workOrderService;
	private final WorkOrderAccessPolicy policy;
	private final WorkOrderStateMachine stateMachine;
	private final WorkOrderDetailAssembler detail;
	private final LineItemRepository lineItems;
	private final RepairServiceRepository services;
	private final PartRepository parts;
	private final EmployeeRepository employees;
	private final AuditService audit;
	private final CurrentActor actor;
	private final Clock clock;
	private final EntityManager entityManager;

	public WorkOrderDetailResponse add(Long orderId, LineItemCreateRequest request) {
		WorkOrder order = loadForLineEdit(orderId, request.unitPrice() != null, request.performerId());
		if ((request.serviceId() == null) == (request.partId() == null)) {
			throw new InvalidRequestException("serviceId", "Exactly one of serviceId and partId must be given.");
		}
		BigDecimal unitOverride = validOverride(request.unitPrice());
		boolean serviceLine = request.serviceId() != null;
		BigDecimal quantity = serviceLine ? validServiceQuantity(request.quantity()) : validPartQuantity(request.quantity());
		// The catalogue entry is read here, so the snapshot is the price of this moment (the purchase price is never read).
		RepairService service = serviceLine ? activeService(request.serviceId()) : null;
		Part part = serviceLine ? null : activePart(request.partId());
		Employee performer = performerFor(request.performerId());
		Instant now = clock.instant();

		LineItem line = serviceLine
				? LineItem.forService(order, service, quantity, unitOverride != null ? unitOverride : service.getPrice(),
						performer, now)
				: LineItem.forPart(order, part, quantity, unitOverride != null ? unitOverride : part.getSalePrice(),
						performer, now);
		lineItems.saveAndFlush(line);
		LOG.info("Line item {} added to work order {}", line.getId(), orderId);
		return finish(order);
	}

	public WorkOrderDetailResponse update(Long orderId, Long lineId, LineItemUpdateRequest request) {
		WorkOrder order = loadForLineEdit(orderId, request.unitPrice() != null, request.performerId());
		LineItem line = findLine(orderId, lineId);
		BigDecimal quantity = line.isServiceLine() ? validServiceQuantity(request.quantity())
				: validPartQuantity(request.quantity());
		BigDecimal unitOverride = validOverride(request.unitPrice());

		boolean changed = false;
		if (line.getQuantity().compareTo(quantity) != 0) {
			line.setQuantity(quantity);
			changed = true;
		}
		if (unitOverride != null && line.getUnitPrice().compareTo(unitOverride) != 0) {
			line.setUnitPrice(unitOverride);
			changed = true;
		}
		if (request.performerId() != null && !request.performerId().equals(idOf(line.getPerformedBy()))) {
			line.setPerformedBy(performerFor(request.performerId()));
			changed = true;
		}
		if (!changed) {
			// A repeated request changes nothing: no new version, no audit entry.
			LOG.debug("Line item {} of work order {} unchanged", lineId, orderId);
			return detail.assemble(order);
		}
		lineItems.flush();
		LOG.info("Line item {} of work order {} updated", lineId, orderId);
		return finish(order);
	}

	public WorkOrderDetailResponse delete(Long orderId, Long lineId) {
		WorkOrder order = loadForLineEdit(orderId, false, null);
		LineItem line = findLine(orderId, lineId);
		lineItems.delete(line);
		lineItems.flush();
		LOG.info("Line item {} removed from work order {}", lineId, orderId);
		return finish(order);
	}

	/**
	 * Locks the order and decides whether this caller may edit its lines now, before anything else is looked at: the
	 * access policy (also covers an order the caller may not see), the MECHANIC restrictions, then the edit window.
	 */
	private WorkOrder loadForLineEdit(Long orderId, boolean sendsUnitPrice, Long performerId) {
		WorkOrder order = workOrderService.loadForUpdate(orderId);
		policy.assertCanModify(order);
		Role role = actor.role();
		if (role == Role.MECHANIC) {
			boolean namesSomeoneElse = performerId != null && !performerId.equals(actor.employeeId());
			if (sendsUnitPrice || namesSomeoneElse || !stateMachine.isLineItemEditableBy(role, order.getStatus())) {
				throw WorkOrderAccessPolicy.denied();
			}
		} else if (!stateMachine.isLineItemEditableBy(role, order.getStatus())) {
			throw new ConflictException("Work order " + orderId + " is " + order.getStatus()
					+ " and its line items can no longer be changed.");
		}
		return order;
	}

	private LineItem findLine(Long orderId, Long lineId) {
		return lineItems.findByIdAndWorkOrderId(lineId, orderId)
				.orElseThrow(() -> ResourceNotFoundException.of("Line item", lineId));
	}

	/** Recomputes the total from the stored lines, records the change, moves the version and builds the answer. */
	private WorkOrderDetailResponse finish(WorkOrder order) {
		List<LineItem> lines = lineItems.findByWorkOrderIdOrderByIdAsc(order.getId());
		BigDecimal newTotal = OrderTotalCalculator.total(lines.stream()
				.map(line -> new PricedLine(line.getQuantity(), line.getUnitPrice())).toList());
		if (newTotal.compareTo(MAX_TOTAL) > 0) {
			throw new InvalidRequestException("quantity", "The order total would exceed " + MAX_TOTAL.toPlainString() + ".");
		}
		BigDecimal oldTotal = order.getTotal();
		if (newTotal.compareTo(oldTotal) != 0) {
			order.setTotal(newTotal);
			audit.record(AuditService.WORK_ORDER, order.getId(), AuditAction.TOTAL_CHANGE, oldTotal.toPlainString(),
					newTotal.toPlainString(), null);
		} else {
			// The lines changed but the total did not (for example a free line), so nothing dirties the order: bump its version
			// explicitly. Pessimistic, because the order is already write-locked and a lower optimistic mode would be ignored.
			entityManager.lock(order, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
		}
		entityManager.flush();
		return detail.assemble(order, lines);
	}

	private Employee performerFor(Long requestedId) {
		if (requestedId == null) {
			Long own = actor.employeeId();
			Optional<Employee> self = own == null ? Optional.empty() : employees.findById(own);
			return self.orElseThrow(() -> new ConflictException(
					"The signed-in account is not linked to an employee, so it cannot be recorded as the performer."));
		}
		Employee performer = employees.findById(requestedId)
				.orElseThrow(() -> ResourceNotFoundException.of("Employee", requestedId));
		if (!performer.isActive()) {
			throw new ConflictException("Employee " + requestedId + " is not active and cannot be the performer.");
		}
		return performer;
	}

	private RepairService activeService(Long id) {
		RepairService service = services.findById(id).orElseThrow(() -> ResourceNotFoundException.of("Service", id));
		if (!service.isActive()) {
			throw new ConflictException("Service " + service.getCode() + " is inactive and cannot be added to an order.");
		}
		return service;
	}

	private Part activePart(Long id) {
		Part part = parts.findById(id).orElseThrow(() -> ResourceNotFoundException.of("Part", id));
		if (!part.isActive()) {
			throw new ConflictException("Part " + part.getSku() + " is inactive and cannot be added to an order.");
		}
		return part;
	}

	/** A service line counts whole jobs: 1, 2, 3 ... ; an omitted quantity is one job. */
	private static BigDecimal validServiceQuantity(BigDecimal quantity) {
		if (quantity == null) {
			return BigDecimal.ONE;
		}
		if (quantity.signum() <= 0 || quantity.stripTrailingZeros().scale() > 0) {
			throw new InvalidRequestException("quantity", "A service line counts whole jobs (1, 2, 3, ...).");
		}
		return quantity;
	}

	/** A part line takes any quantity above zero with up to two decimals (for example litres). */
	private static BigDecimal validPartQuantity(BigDecimal quantity) {
		if (quantity == null) {
			throw new InvalidRequestException("quantity", "A part line needs a quantity.");
		}
		if (quantity.signum() <= 0 || quantity.stripTrailingZeros().scale() > 2) {
			throw new InvalidRequestException("quantity", "The quantity must be greater than zero with at most two decimals.");
		}
		return quantity;
	}

	private static BigDecimal validOverride(BigDecimal unitPrice) {
		if (unitPrice != null && (unitPrice.signum() < 0 || unitPrice.stripTrailingZeros().scale() > 2)) {
			throw new InvalidRequestException("unitPrice", "The unit price must be zero or more with at most two decimals.");
		}
		return unitPrice;
	}

	private static Long idOf(Employee employee) {
		return employee == null ? null : employee.getId();
	}

}
