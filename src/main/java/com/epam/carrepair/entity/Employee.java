package com.epam.carrepair.entity;

import java.math.BigDecimal;
import java.util.Objects;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.domain.money.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * A staff member: an administrator (service advisor) or a mechanic. The hourly rate is informational and never used
 * in pricing. Retired employees are marked inactive instead of being deleted.
 */
@Entity
@Table(name = "employee")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Employee {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "full_name", nullable = false, length = 200)
	private String fullName;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private Role role;

	@Column(name = "hourly_rate", nullable = false, precision = 12, scale = 2)
	private BigDecimal hourlyRate = Money.ZERO;

	@Column(length = 200)
	private String specialization;

	@Column(nullable = false)
	private boolean active = true;

	public Employee(String fullName, Role role, BigDecimal hourlyRate) {
		this.fullName = Objects.requireNonNull(fullName, "fullName");
		this.role = staffRole(role);
		this.hourlyRate = Money.scaleNonNegative(hourlyRate);
	}

	public void setFullName(String fullName) {
		this.fullName = Objects.requireNonNull(fullName, "fullName");
	}

	public void setRole(Role role) {
		this.role = staffRole(role);
	}

	public void setHourlyRate(BigDecimal hourlyRate) {
		this.hourlyRate = Money.scaleNonNegative(hourlyRate);
	}

	public void setSpecialization(String specialization) {
		this.specialization = specialization;
	}

	public void setActive(boolean active) {
		this.active = active;
	}

	private static Role staffRole(Role role) {
		Objects.requireNonNull(role, "role");
		if (role == Role.CUSTOMER) {
			throw new IllegalArgumentException("An employee is either ADMIN or MECHANIC, not " + role);
		}
		return role;
	}

}
