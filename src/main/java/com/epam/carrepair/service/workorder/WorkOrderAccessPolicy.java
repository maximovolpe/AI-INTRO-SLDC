package com.epam.carrepair.service.workorder;

import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.service.CurrentActor;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

/**
 * The one place that decides which caller may see or touch which work order (object-level rules; the endpoint-level
 * role rules stay in {@code @PreAuthorize}).
 * <ul>
 * <li>ADMIN: every order.</li>
 * <li>MECHANIC: only an order assigned to them; an unassigned order is nobody's.</li>
 * <li>CUSTOMER: only an order placed under them, decided from {@code work_order.customer_id}, never from who owns the
 * vehicle today. A customer who owns the vehicle now but was not the order's customer gets nothing; a former owner
 * keeps the orders placed under their name. A customer cannot modify an order.</li>
 * </ul>
 * Every denial is the same {@link AccessDeniedException}, so the answer never tells a caller why, or whether the order
 * exists. Reads the caller's identity from the {@link CurrentActor}; both ids come from the signed token and are only
 * compared with the order's own columns.
 */
@Component
@RequiredArgsConstructor
public class WorkOrderAccessPolicy {

	private final CurrentActor actor;

	/** Throws {@link AccessDeniedException} unless the caller may see the order. */
	public void assertCanRead(WorkOrder order) {
		if (!canRead(order)) {
			throw denied();
		}
	}

	/**
	 * Throws {@link AccessDeniedException} unless the caller may change the order or its children: ADMIN always, a
	 * MECHANIC only on an assigned order, a CUSTOMER never. Which changes each of them may make (for example only ADMIN
	 * may change the header, a mechanic only in some statuses) is for the calling use case to add on top.
	 */
	public void assertCanModify(WorkOrder order) {
		if (!canModify(order)) {
			throw denied();
		}
	}

	public boolean canRead(WorkOrder order) {
		return switch (actor.role()) {
			case ADMIN -> true;
			case MECHANIC -> isAssignedTo(order, actor.employeeId());
			case CUSTOMER -> isPlacedUnder(order, actor.customerId());
		};
	}

	public boolean canModify(WorkOrder order) {
		return switch (actor.role()) {
			case ADMIN -> true;
			case MECHANIC -> isAssignedTo(order, actor.employeeId());
			case CUSTOMER -> false;
		};
	}

	/** The same exception for every reason; usable by a service that has to deny before it has an order to check. */
	public static AccessDeniedException denied() {
		return new AccessDeniedException("Access is denied");
	}

	private static boolean isAssignedTo(WorkOrder order, Long employeeId) {
		return employeeId != null && order.getMechanic() != null && employeeId.equals(order.getMechanic().getId());
	}

	private static boolean isPlacedUnder(WorkOrder order, Long customerId) {
		return customerId != null && customerId.equals(order.getCustomer().getId());
	}

}
