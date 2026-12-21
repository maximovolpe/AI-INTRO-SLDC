package com.epam.carrepair.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

import com.epam.carrepair.domain.money.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** A payment recorded against a work order by a login. The amount is always positive at scale 2. */
@Entity
@Table(name = "payment")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Payment {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "work_order_id", nullable = false, updatable = false)
	private WorkOrder workOrder;

	@Column(nullable = false, precision = 12, scale = 2)
	private BigDecimal amount;

	@Column(name = "paid_at", nullable = false)
	private Instant paidAt;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "recorded_by", nullable = false, updatable = false)
	private UserAccount recordedBy;

	public Payment(WorkOrder workOrder, BigDecimal amount, Instant paidAt, UserAccount recordedBy) {
		this.workOrder = Objects.requireNonNull(workOrder, "workOrder");
		this.amount = positiveAmount(amount);
		this.paidAt = Objects.requireNonNull(paidAt, "paidAt");
		this.recordedBy = Objects.requireNonNull(recordedBy, "recordedBy");
	}

	public void setAmount(BigDecimal amount) {
		this.amount = positiveAmount(amount);
	}

	private static BigDecimal positiveAmount(BigDecimal amount) {
		BigDecimal scaled = Money.scale(amount);
		if (scaled.signum() <= 0) {
			throw new IllegalArgumentException("Payment amount must be positive: " + amount);
		}
		return scaled;
	}

}
