package com.epam.carrepair.domain.money;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentRulesTest {

	@ParameterizedTest(name = "total {0}, paid {1}, new {2} -> {3}")
	@CsvSource({
			"100.00, 0.00, 100.00, true",
			"100.00, 0.00, 100.01, false",
			"100.00, 40.00, 60.00, true",
			"100.00, 40.00, 60.01, false",
			"100.00, 100.00, 0.01, false",
			"0.30, 0.10, 0.20, true",
			"0.30, 0.10, 0.21, false",
			"0.00, 0.00, 0.01, false",
			"100.00, 0.00, 0.00, false",
			"100.00, 0.00, -5.00, false",
			"60.00, 100.00, 0.01, false"})
	void acceptsANewPaymentOnlyWhenItFitsTheOutstandingBalance(String total, String paid, String amount, boolean expected) {
		assertThat(PaymentRules.canRecord(new BigDecimal(total), new BigDecimal(paid), new BigDecimal(amount)))
				.isEqualTo(expected);
	}

	@Test
	void leavesAZeroBalanceAfterTheTenCentAndTwentyCentPaymentsAgainstThirtyCents() {
		BigDecimal total = new BigDecimal("0.30");
		BigDecimal afterFirst = PaymentRules.balanceAfterRecording(total, Money.ZERO, new BigDecimal("0.10"));
		BigDecimal afterSecond = PaymentRules.balanceAfterRecording(total, new BigDecimal("0.10"), new BigDecimal("0.20"));

		assertThat(afterFirst).isEqualByComparingTo("0.20");
		assertThat(afterSecond).isEqualByComparingTo("0.00");
		assertThat(afterSecond.scale()).isEqualTo(2);
	}

	@Test
	void reportsAnOverpaymentAsANegativeBalance() {
		assertThat(PaymentRules.balanceAfterRecording(new BigDecimal("100.00"), new BigDecimal("40.00"), new BigDecimal("70.00")))
				.isEqualByComparingTo("-10.00");
	}

	@ParameterizedTest(name = "total {0}, paid {1}, current {2}, new {3} -> {4}")
	@CsvSource({
			// overpaid after a line removal: total 60, one payment of 100
			"60.00, 100.00, 100.00, 90.00, true",
			"60.00, 100.00, 100.00, 60.00, true",
			"60.00, 100.00, 100.00, 0.01, true",
			"60.00, 60.00, 60.00, 70.00, false",
			"60.00, 60.00, 60.00, 60.01, false",
			// other payments count against the total
			"100.00, 90.00, 50.00, 60.00, true",
			"100.00, 90.00, 50.00, 60.01, false",
			"100.00, 90.00, 50.00, 49.99, true",
			"0.30, 0.30, 0.20, 0.20, true",
			"0.30, 0.30, 0.20, 0.21, false",
			// never zero or negative
			"100.00, 50.00, 50.00, 0.00, false",
			"100.00, 50.00, 50.00, -1.00, false"})
	void acceptsAChangedAmountOnlyWhenItIsLowerOrFitsTheTotalMinusTheOtherPayments(String total, String paid, String current,
			String replacement, boolean expected) {
		assertThat(PaymentRules.canChange(new BigDecimal(total), new BigDecimal(paid), new BigDecimal(current),
				new BigDecimal(replacement))).isEqualTo(expected);
	}

	@Test
	void rejectsNullArguments() {
		assertThatThrownBy(() -> PaymentRules.canRecord(null, Money.ZERO, BigDecimal.ONE))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> PaymentRules.canRecord(BigDecimal.TEN, null, BigDecimal.ONE))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> PaymentRules.canRecord(BigDecimal.TEN, Money.ZERO, null))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> PaymentRules.canChange(BigDecimal.TEN, Money.ZERO, null, BigDecimal.ONE))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void holdsTheLargestAmountTheColumnAccepts() {
		assertThat(PaymentRules.MAX_AMOUNT).isEqualByComparingTo("9999999999.99");
		assertThat(PaymentRules.canRecord(PaymentRules.MAX_AMOUNT, Money.ZERO, PaymentRules.MAX_AMOUNT)).isTrue();
	}

}
