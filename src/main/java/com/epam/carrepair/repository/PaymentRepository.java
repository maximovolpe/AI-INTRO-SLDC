package com.epam.carrepair.repository;

import java.math.BigDecimal;
import java.util.Optional;

import com.epam.carrepair.domain.money.Money;
import com.epam.carrepair.entity.Payment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

	/** The sum of the order's payments, or {@code null} when there are none. Prefer {@link #sumAmountByWorkOrderId}. */
	@Query("select sum(p.amount) from Payment p where p.workOrder.id = :workOrderId")
	BigDecimal findAmountSumByWorkOrderId(@Param("workOrderId") Long workOrderId);

	/** Total paid so far with scale 2; {@code 0.00} when the order has no payments. */
	default BigDecimal sumAmountByWorkOrderId(Long workOrderId) {
		BigDecimal sum = findAmountSumByWorkOrderId(workOrderId);
		return sum == null ? Money.ZERO : Money.scale(sum);
	}

	/** Feeds {@code TransitionRequest.hasPayments}. */
	boolean existsByWorkOrderId(Long workOrderId);

	@EntityGraph(attributePaths = "recordedBy")
	Page<Payment> findByWorkOrderId(Long workOrderId, Pageable pageable);

	/** Scoped lookup so a payment id from another order is never found through this order. */
	Optional<Payment> findByIdAndWorkOrderId(Long id, Long workOrderId);

	/** True when the login recorded any payment; such an account cannot be deleted. */
	boolean existsByRecordedById(Long accountId);

}
