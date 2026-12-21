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

/**
 * One billable line of an order: either a service or a part, never both. The unit price is a snapshot taken when
 * the line was added, so later price-list changes do not alter existing orders. Whether a service quantity must be
 * a whole number is a service-layer rule; the entity only guarantees a positive quantity at scale 2.
 */
@Entity
@Table(name = "line_item")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LineItem {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "work_order_id", nullable = false, updatable = false)
	private WorkOrder workOrder;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "service_id", updatable = false)
	private RepairService service;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "part_id", updatable = false)
	private Part part;

	@Column(nullable = false, precision = 10, scale = 2)
	private BigDecimal quantity;

	@Column(name = "unit_price", nullable = false, precision = 12, scale = 2)
	private BigDecimal unitPrice;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "performed_by")
	private Employee performedBy;

	@Column(name = "performed_at", nullable = false)
	private Instant performedAt;

	private LineItem(WorkOrder workOrder, RepairService service, Part part, BigDecimal quantity, BigDecimal unitPrice,
			Employee performedBy, Instant performedAt) {
		this.workOrder = Objects.requireNonNull(workOrder, "workOrder");
		this.service = service;
		this.part = part;
		this.quantity = positiveQuantity(quantity);
		this.unitPrice = Money.scaleNonNegative(unitPrice);
		this.performedBy = performedBy;
		this.performedAt = Objects.requireNonNull(performedAt, "performedAt");
	}

	/** A service line; {@code unitPrice} is the price snapshotted from the price list. */
	public static LineItem forService(WorkOrder workOrder, RepairService service, BigDecimal quantity,
			BigDecimal unitPrice, Employee performedBy, Instant performedAt) {
		Objects.requireNonNull(service, "service");
		return new LineItem(workOrder, service, null, quantity, unitPrice, performedBy, performedAt);
	}

	/** A part line; {@code unitPrice} is the sale price snapshotted from the price list. */
	public static LineItem forPart(WorkOrder workOrder, Part part, BigDecimal quantity, BigDecimal unitPrice,
			Employee performedBy, Instant performedAt) {
		Objects.requireNonNull(part, "part");
		return new LineItem(workOrder, null, part, quantity, unitPrice, performedBy, performedAt);
	}

	public boolean isServiceLine() {
		return service != null;
	}

	public void setQuantity(BigDecimal quantity) {
		this.quantity = positiveQuantity(quantity);
	}

	public void setUnitPrice(BigDecimal unitPrice) {
		this.unitPrice = Money.scaleNonNegative(unitPrice);
	}

	public void setPerformedBy(Employee performedBy) {
		this.performedBy = performedBy;
	}

	public void setPerformedAt(Instant performedAt) {
		this.performedAt = Objects.requireNonNull(performedAt, "performedAt");
	}

	private static BigDecimal positiveQuantity(BigDecimal quantity) {
		BigDecimal scaled = Money.scale(quantity);
		if (scaled.signum() <= 0) {
			throw new IllegalArgumentException("Quantity must be positive: " + quantity);
		}
		return scaled;
	}

}
