package com.epam.carrepair.repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.epam.carrepair.domain.workorder.WorkOrderStatus;
import com.epam.carrepair.entity.WorkOrder;
import org.springframework.data.jpa.domain.Specification;

/**
 * Composable predicates over work orders. Each one adds a condition only when it is asked for, so a missing filter never
 * becomes a "{@code :param is null or ...}" clause (PostgreSQL cannot bind a null of an unknown type there). Customer,
 * vehicle and mechanic are compared on the foreign key column of {@code work_order}, never on a joined row, so soft-deleted
 * customers and vehicles are neither hidden nor needed, and the current owner of a vehicle plays no role.
 *
 * <p>Visibility ({@link #assignedTo}, {@link #placedUnder}) and user filters are the same kind of predicate and are
 * combined with AND; a caller's own filter therefore can only narrow what the visibility already allows.
 */
public final class WorkOrderSpecifications {

	private WorkOrderSpecifications() {
	}

	public static Specification<WorkOrder> hasStatus(WorkOrderStatus status) {
		return (root, query, builder) -> builder.equal(root.get("status"), status);
	}

	/** Intake date at or after {@code from} (inclusive). */
	public static Specification<WorkOrder> intakeFrom(Instant from) {
		return (root, query, builder) -> builder.greaterThanOrEqualTo(root.<Instant>get("intakeDate"), from);
	}

	/** Intake date at or before {@code to} (inclusive). */
	public static Specification<WorkOrder> intakeTo(Instant to) {
		return (root, query, builder) -> builder.lessThanOrEqualTo(root.<Instant>get("intakeDate"), to);
	}

	/** Orders assigned to the mechanic ({@code work_order.mechanic_id}); an unassigned order matches nobody. */
	public static Specification<WorkOrder> assignedTo(Long mechanicId) {
		return (root, query, builder) -> builder.equal(root.get("mechanic").get("id"), mechanicId);
	}

	public static Specification<WorkOrder> ofVehicle(Long vehicleId) {
		return (root, query, builder) -> builder.equal(root.get("vehicle").get("id"), vehicleId);
	}

	/** Orders placed under the customer ({@code work_order.customer_id}), whoever owns the vehicle today. */
	public static Specification<WorkOrder> placedUnder(Long customerId) {
		return (root, query, builder) -> builder.equal(root.get("customer").get("id"), customerId);
	}

	/** The conjunction of the filters that are not {@code null}; no filter at all matches every order. */
	public static Specification<WorkOrder> matching(WorkOrderStatus status, Instant from, Instant to, Long mechanicId,
			Long vehicleId, Long customerId) {
		List<Specification<WorkOrder>> parts = new ArrayList<>();
		if (status != null) {
			parts.add(hasStatus(status));
		}
		if (from != null) {
			parts.add(intakeFrom(from));
		}
		if (to != null) {
			parts.add(intakeTo(to));
		}
		if (mechanicId != null) {
			parts.add(assignedTo(mechanicId));
		}
		if (vehicleId != null) {
			parts.add(ofVehicle(vehicleId));
		}
		if (customerId != null) {
			parts.add(placedUnder(customerId));
		}
		return Specification.allOf(parts);
	}

}
