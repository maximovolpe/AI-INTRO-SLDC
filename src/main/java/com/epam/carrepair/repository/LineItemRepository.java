package com.epam.carrepair.repository;

import java.util.List;
import java.util.Optional;

import com.epam.carrepair.entity.LineItem;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LineItemRepository extends JpaRepository<LineItem, Long> {

	/** All lines of an order in insertion order, with the catalogue entry and performer fetched for DTO mapping. */
	@EntityGraph(attributePaths = { "service", "part", "performedBy" })
	List<LineItem> findByWorkOrderIdOrderByIdAsc(Long workOrderId);

	/** Scoped lookup so a line id from another order is never found through this order. */
	Optional<LineItem> findByIdAndWorkOrderId(Long id, Long workOrderId);

	/** True when the employee is the performer of any line; such an employee cannot be deleted. */
	boolean existsByPerformedById(Long employeeId);

	/** True when any line was added from this price-list service; such a service cannot be deleted. */
	boolean existsByServiceId(Long serviceId);

	/** True when any line was added from this part; such a part cannot be deleted. */
	boolean existsByPartId(Long partId);

}
