package com.epam.carrepair.domain.money;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Money helpers: every amount handled by the application has scale 2 and is rounded HALF_UP.
 */
public final class Money {

	public static final int SCALE = 2;

	public static final RoundingMode ROUNDING_MODE = RoundingMode.HALF_UP;

	public static final BigDecimal ZERO = BigDecimal.ZERO.setScale(SCALE, ROUNDING_MODE);

	private Money() {
	}

	/**
	 * Returns the amount with scale 2, rounded HALF_UP. Negative amounts are allowed (for example an overpaid balance).
	 *
	 * @throws IllegalArgumentException when the amount is null
	 */
	public static BigDecimal scale(BigDecimal amount) {
		if (amount == null) {
			throw new IllegalArgumentException("Amount must not be null");
		}
		return amount.setScale(SCALE, ROUNDING_MODE);
	}

	/**
	 * Returns the amount with scale 2, rounded HALF_UP, and rejects negative amounts.
	 *
	 * @throws IllegalArgumentException when the amount is null or negative
	 */
	public static BigDecimal scaleNonNegative(BigDecimal amount) {
		BigDecimal scaled = scale(amount);
		if (amount.signum() < 0) {
			throw new IllegalArgumentException("Amount must not be negative: " + amount);
		}
		return scaled;
	}

}
