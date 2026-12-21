package com.epam.carrepair.service.workorder;

import java.util.Optional;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.repository.CustomerRepository;
import com.epam.carrepair.repository.WorkOrderRepository;
import com.epam.carrepair.repository.WorkOrderSpecifications;
import com.epam.carrepair.service.CurrentActor;
import com.epam.carrepair.service.ResourceNotFoundException;
import com.epam.carrepair.service.VehicleService;
import com.epam.carrepair.service.dto.PageResponse;
import com.epam.carrepair.service.dto.WorkOrderFilter;
import com.epam.carrepair.service.dto.WorkOrderResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The paged work order list and the customer and vehicle histories. Rules kept here:
 * <ul>
 * <li>Visibility is part of the query, not a filter applied to its result, so the page contents and the totals count
 * only orders the caller may see. ADMIN: every order. MECHANIC: orders assigned to them. CUSTOMER: orders whose
 * {@code customer_id} is theirs, whoever owns the vehicle today. A MECHANIC or CUSTOMER token without the matching id
 * sees nothing.</li>
 * <li>Filters are ANDed with visibility, so a mechanic who asks for another mechanic, or a customer for another
 * customer, gets an empty page and never learns whether such orders exist.</li>
 * <li>Customer history: an ADMIN for any customer (404 for an unknown id, deleted customers included), a CUSTOMER only
 * for themselves (the same 403 for any other id, existing or not). Vehicle history: an ADMIN gets every order of the
 * vehicle whoever it was placed under; a CUSTOMER must own the vehicle now and still sees only orders placed under
 * them; a MECHANIC has no access. Orders of soft-deleted customers and vehicles are included for ADMIN.</li>
 * <li>Newest first by default. The id breaks ties, so paging through equal intake dates is stable.</li>
 * </ul>
 * Each page costs one data query (customer, vehicle, advisor and mechanic are fetched with it) and one count query.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class WorkOrderQueryService {

	private final WorkOrderRepository workOrders;
	private final CustomerRepository customers;
	private final VehicleService vehicleService;
	private final WorkOrderMapper mapper;
	private final CurrentActor actor;

	/** The orders the caller may see that match every filter that is given. */
	public PageResponse<WorkOrderResponse> list(WorkOrderFilter filter, Pageable pageable) {
		Optional<Specification<WorkOrder>> visible = visibleToCaller();
		if (visible.isEmpty()) {
			return toResponse(Page.empty(pageable));
		}
		Specification<WorkOrder> spec = visible.get().and(WorkOrderSpecifications.matching(filter.status(), filter.from(),
				filter.to(), filter.mechanicId(), filter.vehicleId(), filter.customerId()));
		return page(spec, pageable);
	}

	/** The orders placed under the customer ({@code work_order.customer_id}); ADMIN or that customer only. */
	public PageResponse<WorkOrderResponse> listForCustomer(Long customerId, Pageable pageable) {
		switch (actor.role()) {
			case ADMIN -> {
				if (!customers.existsById(customerId)) {
					throw ResourceNotFoundException.of("Customer", customerId);
				}
			}
			case CUSTOMER -> {
				// Checked before anything is read, so another customer's id and an unknown id are answered alike.
				if (!customerId.equals(actor.customerId())) {
					throw WorkOrderAccessPolicy.denied();
				}
			}
			case MECHANIC -> throw WorkOrderAccessPolicy.denied();
		}
		return page(WorkOrderSpecifications.placedUnder(customerId), pageable);
	}

	/**
	 * The orders of the vehicle. ADMIN: all of them, each with the customer it was placed under, also when the vehicle
	 * is deleted. CUSTOMER: only when they own the vehicle now (the vehicle's own access rule, the same 403 for every
	 * other case), and then only the orders placed under them, so a new owner never sees a previous owner's orders.
	 */
	public PageResponse<WorkOrderResponse> listForVehicle(Long vehicleId, Pageable pageable) {
		// ADMIN: 404 when unknown. Anyone else: the vehicle's uniform 403 for unknown, deleted and foreign vehicles.
		vehicleService.requireReadable(vehicleId);
		Specification<WorkOrder> spec = WorkOrderSpecifications.ofVehicle(vehicleId);
		if (actor.role() == Role.CUSTOMER) {
			spec = spec.and(WorkOrderSpecifications.placedUnder(actor.customerId()));
		}
		return page(spec, pageable);
	}

	/** The visibility of the caller as a predicate, or empty when the caller can see no order at all. */
	private Optional<Specification<WorkOrder>> visibleToCaller() {
		return switch (actor.role()) {
			case ADMIN -> Optional.of(Specification.unrestricted());
			case MECHANIC -> Optional.ofNullable(actor.employeeId()).map(WorkOrderSpecifications::assignedTo);
			case CUSTOMER -> Optional.ofNullable(actor.customerId()).map(WorkOrderSpecifications::placedUnder);
		};
	}

	private PageResponse<WorkOrderResponse> page(Specification<WorkOrder> spec, Pageable pageable) {
		return toResponse(workOrders.findAll(spec, withStableTail(pageable)));
	}

	private PageResponse<WorkOrderResponse> toResponse(Page<WorkOrder> page) {
		Role role = actor.role();
		return PageResponse.from(page, order -> mapper.toResponse(order, role));
	}

	/** The id breaks ties, in the direction of the first sort order. */
	private static Pageable withStableTail(Pageable pageable) {
		Sort sort = pageable.getSort();
		if (sort.isUnsorted() || sort.getOrderFor("id") != null) {
			return pageable;
		}
		Sort.Direction direction = sort.iterator().next().getDirection();
		return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sort.and(Sort.by(direction, "id")));
	}

}
