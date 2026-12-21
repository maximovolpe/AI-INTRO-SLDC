package com.epam.carrepair.entity;

import java.math.BigDecimal;
import java.util.Objects;

import com.epam.carrepair.domain.money.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * A job in the price list. {@code price} is a flat price per job and {@code standardHours} is informational only; it
 * never enters pricing. Retired entries are marked inactive instead of being deleted.
 */
@Entity
@Table(name = "repair_service")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RepairService {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, length = 50)
	private String code;

	@Column(nullable = false, length = 200)
	private String name;

	@Column(name = "standard_hours", nullable = false, precision = 6, scale = 2)
	private BigDecimal standardHours;

	@Column(nullable = false, precision = 12, scale = 2)
	private BigDecimal price;

	@Column(nullable = false)
	private boolean active = true;

	public RepairService(String code, String name, BigDecimal standardHours, BigDecimal price) {
		this.code = Objects.requireNonNull(code, "code");
		this.name = Objects.requireNonNull(name, "name");
		this.standardHours = positiveHours(standardHours);
		this.price = Money.scaleNonNegative(price);
	}

	public void setCode(String code) {
		this.code = Objects.requireNonNull(code, "code");
	}

	public void setName(String name) {
		this.name = Objects.requireNonNull(name, "name");
	}

	public void setStandardHours(BigDecimal standardHours) {
		this.standardHours = positiveHours(standardHours);
	}

	public void setPrice(BigDecimal price) {
		this.price = Money.scaleNonNegative(price);
	}

	public void setActive(boolean active) {
		this.active = active;
	}

	private static BigDecimal positiveHours(BigDecimal hours) {
		BigDecimal scaled = Money.scale(hours);
		if (scaled.signum() <= 0) {
			throw new IllegalArgumentException("Standard hours must be greater than zero: " + hours);
		}
		return scaled;
	}

}
