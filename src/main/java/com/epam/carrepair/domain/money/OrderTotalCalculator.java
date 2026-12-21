package com.epam.carrepair.domain.money;

import java.math.BigDecimal;
import java.util.Collection;

/**
 * Computes work order totals. Each line total is rounded to 2 decimals (HALF_UP) before summing, so the order total
 * always equals the sum of the displayed line totals.
 */
public final class OrderTotalCalculator {

	private OrderTotalCalculator() {
	}

	/**
	 * Returns {@code quantity x unitPrice} rounded HALF_UP to 2 decimals.
	 *
	 * @throws IllegalArgumentException when the line is null
	 */
	public static BigDecimal lineTotal(PricedLine line) {
		if (line == null) {
			throw new IllegalArgumentException("Line must not be null");
		}
		return Money.scale(line.quantity().multiply(line.unitPrice()));
	}

	/**
	 * Returns the sum of the rounded line totals; {@code 0.00} for an empty collection.
	 *
	 * @throws IllegalArgumentException when the collection or one of its lines is null
	 */
	public static BigDecimal total(Collection<PricedLine> lines) {
		if (lines == null) {
			throw new IllegalArgumentException("Lines must not be null");
		}
		BigDecimal total = Money.ZERO;
		for (PricedLine line : lines) {
			total = total.add(lineTotal(line));
		}
		return total;
	}

	/**
	 * Returns {@code total - sum(payments)} with scale 2. The result is negative when the order is overpaid.
	 *
	 * @throws IllegalArgumentException when the total is null or negative, or a payment is null or negative
	 */
	public static BigDecimal outstanding(BigDecimal total, Collection<BigDecimal> payments) {
		if (payments == null) {
			throw new IllegalArgumentException("Payments must not be null");
		}
		BigDecimal outstanding = Money.scaleNonNegative(total);
		for (BigDecimal payment : payments) {
			outstanding = outstanding.subtract(Money.scaleNonNegative(payment));
		}
		return outstanding;
	}

}
