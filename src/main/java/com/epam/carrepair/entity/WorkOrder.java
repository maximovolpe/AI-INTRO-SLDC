package com.epam.carrepair.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

import com.epam.carrepair.domain.money.Money;
import com.epam.carrepair.domain.workorder.WorkOrderStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * A repair order. The customer is fixed when the order is created (it has no setter and is not updatable), so a later
 * ownership transfer of the vehicle never changes who may see the order. Status changes are only applied by the
 * transition service after {@code WorkOrderStateMachine} accepted them; this class holds no transition logic. All
 * associations are lazy: services map to DTOs inside their transaction.
 */
@Entity
@Table(name = "work_order")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WorkOrder {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "customer_id", nullable = false, updatable = false)
	private Customer customer;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "vehicle_id", nullable = false)
	private Vehicle vehicle;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private WorkOrderStatus status;

	@Column(length = 2000)
	private String complaint;

	@Column(name = "intake_date", nullable = false)
	private Instant intakeDate;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "advisor_id", nullable = false)
	private Employee advisor;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "mechanic_id")
	private Employee mechanic;

	@Column(name = "diagnostic_notes", length = 4000)
	private String diagnosticNotes;

	@Column(nullable = false, precision = 12, scale = 2)
	private BigDecimal total = Money.ZERO;

	@Column(name = "started_at")
	private Instant startedAt;

	@Column(name = "ready_at")
	private Instant readyAt;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Version
	@Column(nullable = false)
	private long version;

	/** Creates an appointment whose intake date is the creation time; the total starts at 0.00. */
	public WorkOrder(Customer customer, Vehicle vehicle, Employee advisor, Instant createdAt) {
		this.customer = Objects.requireNonNull(customer, "customer");
		this.vehicle = Objects.requireNonNull(vehicle, "vehicle");
		this.advisor = Objects.requireNonNull(advisor, "advisor");
		this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
		this.intakeDate = createdAt;
		this.status = WorkOrderStatus.APPOINTMENT;
	}

	/** Applies a status that the state machine has already validated. */
	public void setStatus(WorkOrderStatus status) {
		this.status = Objects.requireNonNull(status, "status");
	}

	public void setVehicle(Vehicle vehicle) {
		this.vehicle = Objects.requireNonNull(vehicle, "vehicle");
	}

	public void setComplaint(String complaint) {
		this.complaint = complaint;
	}

	public void setIntakeDate(Instant intakeDate) {
		this.intakeDate = Objects.requireNonNull(intakeDate, "intakeDate");
	}

	public void setAdvisor(Employee advisor) {
		this.advisor = Objects.requireNonNull(advisor, "advisor");
	}

	public void setMechanic(Employee mechanic) {
		this.mechanic = mechanic;
	}

	public void setDiagnosticNotes(String diagnosticNotes) {
		this.diagnosticNotes = diagnosticNotes;
	}

	/** Stores the server-computed total with scale 2 (HALF_UP); negative totals are rejected. */
	public void setTotal(BigDecimal total) {
		this.total = Money.scaleNonNegative(total);
	}

	public void setStartedAt(Instant startedAt) {
		this.startedAt = startedAt;
	}

	public void setReadyAt(Instant readyAt) {
		this.readyAt = readyAt;
	}

}
