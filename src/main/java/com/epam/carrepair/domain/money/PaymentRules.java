package com.epam.carrepair.domain.money;

import java.math.BigDecimal;
import java.util.List;

/**
 * The money rules of recording and correcting payments (Assumption 10), as pure functions over amounts so that no
 * service does its own arithmetic. Every amount is compared at scale 2; the balance is always
 * {@link OrderTotalCalculator#outstanding}, so a payment never changes how a balance is computed.
 * <ul>
 * <li><b>Record:</b> the amount is above zero and at most the outstanding balance, so the balance never goes below
 * zero through a new payment.</li>
 * <li><b>Change:</b> the new amount is above zero and either lower than the current one (always accepted, so an order
 * that became overpaid after its total was reduced can be corrected) or at most the total minus the other payments.</li>
 * </ul>
 * Whether the order is in a status that allows payments at all is the state machine's decision, not this class's.
 */
public final class PaymentRules {

	/** The largest amount a {@code NUMERIC(12,2)} column holds. */
	public static final BigDecimal MAX_AMOUNT = new BigDecimal("9999999999.99");

	private PaymentRules() {
	}

	/**
	 * Whether a new payment of {@code amount} may be recorded.
	 *
	 * @param total       the order total
	 * @param alreadyPaid the sum of the payments recorded so far
	 * @throws IllegalArgumentException when an argument is null or the total or the paid sum is negative
	 */
	public static boolean canRecord(BigDecimal total, BigDecimal alreadyPaid, BigDecimal amount) {
		BigDecimal payment = Money.scale(amount);
		return payment.signum() > 0 && balanceAfterRecording(total, alreadyPaid, payment).signum() >= 0;
	}

	/**
	 * The outstanding balance once a new payment of {@code amount} is recorded; negative when it would overpay.
	 */
	public static BigDecimal balanceAfterRecording(BigDecimal total, BigDecimal alreadyPaid, BigDecimal amount) {
		if (alreadyPaid == null) {
			throw new IllegalArgumentException("The paid sum must not be null");
		}
		return OrderTotalCalculator.outstanding(total, List.of(alreadyPaid, Money.scaleNonNegative(amount)));
	}

	/**
	 * Whether a payment of {@code currentAmount} may be replaced by {@code newAmount}. An equal amount is not a change and
	 * is for the caller to treat as a no-op before asking.
	 *
	 * @param total         the order total
	 * @param alreadyPaid   the sum of all payments, including the one being changed
	 * @param currentAmount the amount of the payment being changed
	 * @throws IllegalArgumentException when an argument is null or the total or the paid sum is negative
	 */
	public static boolean canChange(BigDecimal total, BigDecimal alreadyPaid, BigDecimal currentAmount,
			BigDecimal newAmount) {
		BigDecimal replacement = Money.scale(newAmount);
		if (replacement.signum() <= 0) {
			return false;
		}
		BigDecimal current = Money.scaleNonNegative(currentAmount);
		return replacement.compareTo(current) < 0
				|| balanceAfterRecording(total, alreadyPaid, replacement).add(current).signum() >= 0;
	}

}
