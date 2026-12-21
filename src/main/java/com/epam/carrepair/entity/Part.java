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
 * A spare part in the catalogue. Line items snapshot {@code salePrice}; {@code purchasePrice} is never charged to a
 * customer. Retired parts are marked inactive instead of being deleted.
 */
@Entity
@Table(name = "part")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Part {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, length = 50)
	private String sku;

	@Column(nullable = false, length = 200)
	private String name;

	@Column(name = "purchase_price", nullable = false, precision = 12, scale = 2)
	private BigDecimal purchasePrice;

	@Column(name = "sale_price", nullable = false, precision = 12, scale = 2)
	private BigDecimal salePrice;

	@Column(nullable = false)
	private boolean active = true;

	public Part(String sku, String name, BigDecimal purchasePrice, BigDecimal salePrice) {
		this.sku = Objects.requireNonNull(sku, "sku");
		this.name = Objects.requireNonNull(name, "name");
		this.purchasePrice = Money.scaleNonNegative(purchasePrice);
		this.salePrice = Money.scaleNonNegative(salePrice);
	}

	public void setSku(String sku) {
		this.sku = Objects.requireNonNull(sku, "sku");
	}

	public void setName(String name) {
		this.name = Objects.requireNonNull(name, "name");
	}

	public void setPurchasePrice(BigDecimal purchasePrice) {
		this.purchasePrice = Money.scaleNonNegative(purchasePrice);
	}

	public void setSalePrice(BigDecimal salePrice) {
		this.salePrice = Money.scaleNonNegative(salePrice);
	}

	public void setActive(boolean active) {
		this.active = active;
	}

}
