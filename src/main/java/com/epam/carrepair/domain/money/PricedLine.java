package com.epam.carrepair.domain.money;

import java.math.BigDecimal;

/**
 * A priced order line: a quantity (jobs for services, possibly fractional units for parts) at a unit price.
 *
 * @param quantity  greater than zero
 * @param unitPrice zero or greater
 */
public record PricedLine(BigDecimal quantity, BigDecimal unitPrice) {

	public PricedLine {
		if (quantity == null) {
			throw new IllegalArgumentException("Quantity must not be null");
		}
		if (quantity.signum() <= 0) {
			throw new IllegalArgumentException("Quantity must be greater than zero: " + quantity);
		}
		if (unitPrice == null) {
			throw new IllegalArgumentException("Unit price must not be null");
		}
		if (unitPrice.signum() < 0) {
			throw new IllegalArgumentException("Unit price must not be negative: " + unitPrice);
		}
	}

}
