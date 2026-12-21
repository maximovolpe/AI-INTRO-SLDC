package com.epam.carrepair.entity;

import java.time.Instant;
import java.util.Objects;

import com.epam.carrepair.domain.Normalisers;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * A person or company that brings vehicles to the station. Customers are soft-deleted through {@code deleted};
 * repositories expose explicit queries for live rows and never filter globally.
 */
@Entity
@Table(name = "customer")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Customer {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "full_name", nullable = false, length = 200)
	private String fullName;

	@Column(nullable = false, length = 32)
	private String phone;

	@Column(length = 254)
	private String email;

	@Column(nullable = false)
	private boolean deleted;

	@Column(name = "deleted_at")
	private Instant deletedAt;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Version
	@Column(nullable = false)
	private long version;

	public Customer(String fullName, String phone, String email, Instant createdAt) {
		this.fullName = Objects.requireNonNull(fullName, "fullName");
		this.phone = Objects.requireNonNull(Normalisers.phone(phone), "phone");
		this.email = email;
		this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
	}

	public void setFullName(String fullName) {
		this.fullName = Objects.requireNonNull(fullName, "fullName");
	}

	public void setPhone(String phone) {
		this.phone = Objects.requireNonNull(Normalisers.phone(phone), "phone");
	}

	public void setEmail(String email) {
		this.email = email;
	}

	/** Marks the customer deleted; deleting twice keeps the first deletion time. */
	public void markDeleted(Instant at) {
		Objects.requireNonNull(at, "at");
		if (deleted) {
			return;
		}
		deleted = true;
		deletedAt = at;
	}

}
