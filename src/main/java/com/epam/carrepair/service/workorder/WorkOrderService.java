package com.epam.carrepair.service.workorder;

import java.time.Clock;
import java.util.Objects;
import java.util.Optional;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.domain.workorder.WorkOrderStateMachine;
import com.epam.carrepair.domain.workorder.WorkOrderStatus;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.repository.EmployeeRepository;
import com.epam.carrepair.repository.WorkOrderRepository;
import com.epam.carrepair.service.ConflictException;
import com.epam.carrepair.service.CurrentActor;
import com.epam.carrepair.service.CustomerService;
import com.epam.carrepair.service.EmployeeService;
import com.epam.carrepair.service.ResourceNotFoundException;
import com.epam.carrepair.service.VehicleService;
import com.epam.carrepair.service.dto.WorkOrderCreateRequest;
import com.epam.carrepair.service.dto.WorkOrderDetailResponse;
import com.epam.carrepair.service.dto.WorkOrderUpdateRequest;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creating, reading and editing the header of a work order. Rules kept here:
 * <ul>
 * <li>Only ADMIN creates or edits an order (the controller enforces the role and the service checks it again). The
 * responsible advisor is the caller's employee, never a request field.</li>
 * <li>An order is created as an Appointment with a total of 0.00. Its customer and vehicle are fixed for good. The
 * customer must be active and the vehicle active and currently owned by that customer. Both rows are locked while
 * the order is inserted, so a concurrent customer delete or ownership transfer cannot leave an order that contradicts
 * them; a customer delete that arrives later keeps the order readable (soft-delete never removes orders).</li>
 * <li>The assignee must be an active mechanic. It is checked only when the assignment changes, so editing the
 * complaint of an order whose mechanic was deactivated since is still possible.</li>
 * <li>The complaint and the mechanic can be edited until the order is Ready ({@code isDetailEditable}); after that
 * the answer is 409. An order that has left Appointment must keep a complaint and a mechanic.</li>
 * <li>Reading is allowed by {@link WorkOrderAccessPolicy}. For an unknown id an ADMIN gets 404, anyone else the same
 * 403 as for an order they may not see, so the answer does not reveal whether an order exists. Orders of soft-deleted
 * customers and vehicles stay readable.</li>
 * </ul>
 * Creating and editing are not audited: the audit log records status and amount changes, and those arrive with the line
 * item, payment and transition increments.
 */
@Service
@Transactional
@RequiredArgsConstructor
public class WorkOrderService {

	private static final Logger LOG = LoggerFactory.getLogger(WorkOrderService.class);

	private final WorkOrderRepository workOrders;
	private final EmployeeRepository employees;
	private final CustomerService customerService;
	private final VehicleService vehicleService;
	private final EmployeeService employeeService;
	private final WorkOrderAccessPolicy policy;
	private final WorkOrderDetailAssembler detail;
	private final WorkOrderStateMachine stateMachine;
	private final CurrentActor actor;
	private final Clock clock;

	public WorkOrderDetailResponse create(WorkOrderCreateRequest request) {
		requireAdmin();
		Employee advisor = callerAsAdvisor();
		// Same lock order everywhere (customer, then vehicle), the order in which the cascades and transfers take them.
		Customer customer = customerService.requireActiveForUpdate(request.customerId());
		Vehicle vehicle = vehicleService.requireActiveForUpdate(request.vehicleId());
		if (!customer.getId().equals(vehicle.getCustomer().getId())) {
			throw new ConflictException("Vehicle " + vehicle.getId() + " does not belong to customer " + customer.getId() + ".");
		}
		Employee mechanic = request.mechanicId() == null ? null : employeeService.requireActiveMechanic(request.mechanicId());

		WorkOrder order = new WorkOrder(customer, vehicle, advisor, clock.instant());
		if (request.intakeDate() != null) {
			order.setIntakeDate(request.intakeDate());
		}
		order.setComplaint(clean(request.complaint()));
		order.setMechanic(mechanic);
		// Flushed so a constraint violation surfaces here and the generated id is known.
		workOrders.saveAndFlush(order);
		LOG.info("Work order {} created for customer {} and vehicle {}", order.getId(), customer.getId(), vehicle.getId());
		return detail.assemble(order);
	}

	/** The order as the caller may see it: the staff variant for ADMIN and MECHANIC, the customer variant for a CUSTOMER. */
	@Transactional(readOnly = true)
	public WorkOrderDetailResponse get(Long id) {
		WorkOrder order = workOrders.findWithAssociationsById(id).orElseThrow(() -> missing(id));
		policy.assertCanRead(order);
		return detail.assemble(order);
	}

	/**
	 * Replaces the complaint and the mechanic. The customer and the vehicle never change. Allowed until the order is
	 * Ready (409 afterwards).
	 */
	public WorkOrderDetailResponse update(Long id, WorkOrderUpdateRequest request) {
		requireAdmin();
		WorkOrder order = loadForUpdate(id);
		policy.assertCanModify(order);
		if (!stateMachine.isDetailEditable(order.getStatus())) {
			throw new ConflictException("Work order " + id + " is " + order.getStatus() + " and can no longer be edited.");
		}
		String complaint = clean(request.complaint());
		Employee mechanic = resolveMechanic(order, request.mechanicId());
		if (order.getStatus() != WorkOrderStatus.APPOINTMENT && (complaint == null || mechanic == null)) {
			throw new ConflictException("Work order " + id + " is past Appointment and must keep a complaint and a mechanic.");
		}
		order.setComplaint(complaint);
		order.setMechanic(mechanic);
		// Flushed so a concurrent edit that slipped past the lock fails here, not at commit.
		workOrders.flush();
		LOG.info("Work order {} updated", id);
		return detail.assemble(order);
	}

	/**
	 * Loads the order with a write lock for every mutation of it or its children (line items, payments, transitions,
	 * notes, photos). It must run inside the caller's transaction (anything else fails), and it already checks that the
	 * caller may see the order: unknown id is 404 for an ADMIN and 403 for anyone else, an order the caller may not see
	 * is 403. The caller still has to call {@code WorkOrderAccessPolicy.assertCanModify} (or its own stricter rule).
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public WorkOrder loadForUpdate(Long id) {
		WorkOrder order = workOrders.findByIdForUpdate(id).orElseThrow(() -> missing(id));
		policy.assertCanRead(order);
		return order;
	}

	private Employee resolveMechanic(WorkOrder order, Long requestedId) {
		Employee current = order.getMechanic();
		Long currentId = current == null ? null : current.getId();
		if (Objects.equals(requestedId, currentId)) {
			return current;
		}
		return requestedId == null ? null : employeeService.requireActiveMechanic(requestedId);
	}

	/**
	 * Every ADMIN login belongs to an employee (the schema enforces it), so this only fails for a token whose employee
	 * has been deleted since it was issued, or one that carries no employee id. A work order cannot exist without an
	 * advisor, so that caller gets a conflict instead of an order without one.
	 */
	private Employee callerAsAdvisor() {
		Long employeeId = actor.employeeId();
		Optional<Employee> advisor = employeeId == null ? Optional.empty() : employees.findById(employeeId);
		return advisor.orElseThrow(() -> new ConflictException(
				"The signed-in account is not linked to an employee, so it cannot act as the service advisor."));
	}

	private void requireAdmin() {
		if (actor.role() != Role.ADMIN) {
			throw WorkOrderAccessPolicy.denied();
		}
	}

	private RuntimeException missing(Long id) {
		return actor.role() == Role.ADMIN ? ResourceNotFoundException.of("Work order", id) : WorkOrderAccessPolicy.denied();
	}

	private static String clean(String text) {
		return text == null || text.isBlank() ? null : text.strip();
	}

}
