package com.epam.carrepair.entity;

import java.util.Objects;

import com.epam.carrepair.domain.Role;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * A login. A staff account (ADMIN or MECHANIC) belongs to exactly one employee; a CUSTOMER account to exactly one
 * customer, referenced by id only. The password hash is never part of {@link #toString()}.
 */
@Entity
@Table(name = "user_account")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UserAccount {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, length = 100)
	private String username;

	@Column(name = "password_hash", nullable = false, length = 255)
	private String passwordHash;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private Role role;

	@OneToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "employee_id")
	private Employee employee;

	@Column(name = "customer_id")
	private Long customerId;

	@Column(nullable = false)
	private boolean enabled = true;

	private UserAccount(String username, String passwordHash, Role role, Employee employee, Long customerId) {
		this.username = Objects.requireNonNull(username, "username");
		this.passwordHash = Objects.requireNonNull(passwordHash, "passwordHash");
		this.role = role;
		this.employee = employee;
		this.customerId = customerId;
	}

	/** Creates an enabled login for an employee; the account role is the employee's role. */
	public static UserAccount forEmployee(String username, String passwordHash, Employee employee) {
		Objects.requireNonNull(employee, "employee");
		return new UserAccount(username, passwordHash, employee.getRole(), employee, null);
	}

	/** Creates an enabled CUSTOMER login for the customer with the given id. */
	public static UserAccount forCustomer(String username, String passwordHash, Long customerId) {
		Objects.requireNonNull(customerId, "customerId");
		return new UserAccount(username, passwordHash, Role.CUSTOMER, null, customerId);
	}

	public void setPasswordHash(String passwordHash) {
		this.passwordHash = Objects.requireNonNull(passwordHash, "passwordHash");
	}

	public void setEnabled(boolean enabled) {
		this.enabled = enabled;
	}

	/**
	 * Keeps a staff login in step with a role change of its employee. Only ADMIN and MECHANIC are accepted, and only
	 * for a login that belongs to an employee: a CUSTOMER login keeps its role for good.
	 */
	public void setRole(Role role) {
		Objects.requireNonNull(role, "role");
		if (employee == null || role == Role.CUSTOMER) {
			throw new IllegalArgumentException("Only the role of a staff account can change, and only to ADMIN or MECHANIC");
		}
		this.role = role;
	}

	@Override
	public String toString() {
		return "UserAccount[id=" + id + ", username=" + username + ", role=" + role + ", customerId=" + customerId
				+ ", enabled=" + enabled + "]";
	}

}
