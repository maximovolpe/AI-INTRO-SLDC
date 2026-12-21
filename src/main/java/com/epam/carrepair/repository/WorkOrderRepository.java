package com.epam.carrepair.repository;

import java.util.Optional;

import com.epam.carrepair.entity.WorkOrder;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

public interface WorkOrderRepository extends JpaRepository<WorkOrder, Long>, JpaSpecificationExecutor<WorkOrder> {

	/**
	 * Loads the order with a pessimistic write lock ({@code SELECT ... FOR UPDATE}). This is the mandatory entry point
	 * for every mutation of an order or its children (line items, payments, transitions); it must run inside the
	 * caller's transaction, and a concurrent caller waits until that transaction ends and then sees its changes.
	 * The lock wait is bounded so a stuck holder fails the waiting request instead of hanging it.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "5000"))
	@Query("select w from WorkOrder w where w.id = :id")
	Optional<WorkOrder> findByIdForUpdate(@Param("id") Long id);

	/**
	 * Loads one order together with its customer, vehicle, advisor and mechanic in a single query, for read paths that
	 * show them (open-in-view is off, so lazy loading outside the transaction is not an option). No lock.
	 */
	@EntityGraph(attributePaths = {"customer", "vehicle", "advisor", "mechanic"})
	@Query("select w from WorkOrder w where w.id = :id")
	Optional<WorkOrder> findWithAssociationsById(@Param("id") Long id);

	/**
	 * A page of orders that match the specification, with customer, vehicle, advisor and mechanic fetched by the same
	 * query (all four are to-one, so the database still pages), which keeps a list at one data query and one count query
	 * however many orders it holds. The count query ignores the graph. Overrides the inherited method only to add it.
	 */
	@Override
	@EntityGraph(attributePaths = {"customer", "vehicle", "advisor", "mechanic"})
	Page<WorkOrder> findAll(Specification<WorkOrder> spec, Pageable pageable);

	/** True when the employee is the advisor or the assigned mechanic of any order; such an employee cannot be deleted. */
	boolean existsByAdvisorIdOrMechanicId(Long advisorId, Long mechanicId);

}
