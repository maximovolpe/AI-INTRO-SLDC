package com.epam.carrepair.entity;

import java.time.Instant;
import java.util.Objects;

import com.epam.carrepair.domain.Normalisers;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
 * A customer's vehicle. The owner is a mutable association so an administrator can transfer ownership; work orders
 * keep the customer they were placed under. VIN is unique across soft-deleted rows as well.
 */
@Entity
@Table(name = "vehicle")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Vehicle {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "customer_id", nullable = false)
	private Customer customer;

	@Column(nullable = false, length = 100)
	private String make;

	@Column(nullable = false, length = 100)
	private String model;

	@Column(name = "model_year")
	private Integer modelYear;

	@Column(nullable = false, length = 32)
	private String vin;

	@Column(name = "license_plate", nullable = false, length = 32)
	private String licensePlate;

	@Column(nullable = false)
	private int mileage;

	@Column(length = 50)
	private String color;

	@Column(name = "photo_path", length = 500)
	private String photoPath;

	@Column(nullable = false)
	private boolean deleted;

	@Column(name = "deleted_at")
	private Instant deletedAt;

	@Version
	@Column(nullable = false)
	private long version;

	public Vehicle(Customer customer, String make, String model, String vin, String licensePlate) {
		this.customer = Objects.requireNonNull(customer, "customer");
		this.make = Objects.requireNonNull(make, "make");
		this.model = Objects.requireNonNull(model, "model");
		this.vin = Objects.requireNonNull(Normalisers.vin(vin), "vin");
		this.licensePlate = Objects.requireNonNull(Normalisers.licensePlate(licensePlate), "licensePlate");
	}

	/** Transfers ownership. Whether the new owner may receive vehicles is decided by the service. */
	public void setCustomer(Customer customer) {
		this.customer = Objects.requireNonNull(customer, "customer");
	}

	public void setMake(String make) {
		this.make = Objects.requireNonNull(make, "make");
	}

	public void setModel(String model) {
		this.model = Objects.requireNonNull(model, "model");
	}

	public void setModelYear(Integer modelYear) {
		this.modelYear = modelYear;
	}

	public void setVin(String vin) {
		this.vin = Objects.requireNonNull(Normalisers.vin(vin), "vin");
	}

	public void setLicensePlate(String licensePlate) {
		this.licensePlate = Objects.requireNonNull(Normalisers.licensePlate(licensePlate), "licensePlate");
	}

	public void setMileage(int mileage) {
		this.mileage = mileage;
	}

	public void setColor(String color) {
		this.color = color;
	}

	public void setPhotoPath(String photoPath) {
		this.photoPath = photoPath;
	}

	/** Marks the vehicle deleted; deleting twice keeps the first deletion time. */
	public void markDeleted(Instant at) {
		Objects.requireNonNull(at, "at");
		if (deleted) {
			return;
		}
		deleted = true;
		deletedAt = at;
	}

}
