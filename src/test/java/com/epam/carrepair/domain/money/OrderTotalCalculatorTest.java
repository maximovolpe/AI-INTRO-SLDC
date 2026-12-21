package com.epam.carrepair.domain.money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderTotalCalculatorTest {

	private static PricedLine line(String quantity, String unitPrice) {
		return new PricedLine(new BigDecimal(quantity), new BigDecimal(unitPrice));
	}

	private static BigDecimal amount(String value) {
		return new BigDecimal(value);
	}

	@Test
	void computesLineTotalWithTwoDecimals() {
		BigDecimal total = OrderTotalCalculator.lineTotal(line("2", "50.00"));

		assertThat(total).isEqualByComparingTo("100.00");
		assertThat(total.scale()).isEqualTo(2);
	}

	@Test
	void roundsLineTotalHalfUp() {
		assertThat(OrderTotalCalculator.lineTotal(line("1.50", "49.99"))).isEqualByComparingTo("74.99");
		assertThat(OrderTotalCalculator.lineTotal(line("0.25", "199.99"))).isEqualByComparingTo("50.00");
		assertThat(OrderTotalCalculator.lineTotal(line("1", "0.005"))).isEqualByComparingTo("0.01");
		assertThat(OrderTotalCalculator.lineTotal(line("1", "0.004"))).isEqualByComparingTo("0.00");
	}

	@Test
	void sumsMixedServiceAndPartLinesToTheHandComputedTotal() {
		List<PricedLine> lines = List.of(
				line("2", "50.00"),
				line("1.50", "49.99"),
				line("3", "12.35"),
				line("0.25", "199.99"));

		BigDecimal total = OrderTotalCalculator.total(lines);

		// 100.00 + 74.99 (74.985) + 37.05 + 50.00 (49.9975)
		assertThat(total).isEqualByComparingTo("262.04");
		assertThat(total.scale()).isEqualTo(2);
	}

	@Test
	void sumsRoundedLineTotalsInsteadOfRoundingTheUnroundedSum() {
		List<PricedLine> lines = List.of(line("0.333", "1.00"), line("0.333", "1.00"), line("0.333", "1.00"));

		BigDecimal total = OrderTotalCalculator.total(lines);

		// each line 0.333 -> 0.33; the unrounded sum 0.999 would give 1.00
		assertThat(total).isEqualByComparingTo("0.99");
		assertThat(total.scale()).isEqualTo(2);
	}

	@Test
	void roundsThirdsStyleLineTotalsHalfUp() {
		assertThat(OrderTotalCalculator.lineTotal(line("0.333", "10.00"))).isEqualByComparingTo("3.33");
		assertThat(OrderTotalCalculator.lineTotal(line("0.335", "10.00"))).isEqualByComparingTo("3.35");
		assertThat(OrderTotalCalculator.lineTotal(line("0.3333", "0.15"))).isEqualByComparingTo("0.05");
		assertThat(OrderTotalCalculator.lineTotal(line("0.333", "0.016"))).isEqualByComparingTo("0.01");
	}

	@Test
	void returnsZeroWithScaleTwoForAnEmptyList() {
		BigDecimal total = OrderTotalCalculator.total(List.of());

		assertThat(total).isEqualByComparingTo(BigDecimal.ZERO);
		assertThat(total.scale()).isEqualTo(2);
	}

	@Test
	void acceptsAZeroPricedLine() {
		BigDecimal total = OrderTotalCalculator.total(List.of(line("3", "0.00")));

		assertThat(total).isEqualByComparingTo("0.00");
		assertThat(total.scale()).isEqualTo(2);
	}

	@Test
	void totalEqualsSumOfLineTotalsForSeededRandomLineSets() {
		Random random = new Random(20261216L);

		for (int run = 0; run < 1_000; run++) {
			int size = random.nextInt(0, 12);
			List<PricedLine> lines = new ArrayList<>();
			BigDecimal expected = BigDecimal.ZERO;
			for (int i = 0; i < size; i++) {
				BigDecimal quantity = BigDecimal.valueOf(random.nextInt(1, 100_000), 3);
				BigDecimal unitPrice = BigDecimal.valueOf(random.nextInt(0, 2_000_000), 2 + random.nextInt(0, 3));
				lines.add(new PricedLine(quantity, unitPrice));
				expected = expected.add(quantity.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP));
			}

			BigDecimal total = OrderTotalCalculator.total(lines);

			assertThat(total).as("run %d", run).isEqualByComparingTo(expected);
			assertThat(total.scale()).as("scale of run %d", run).isEqualTo(2);
			BigDecimal sumOfLineTotals = lines.stream()
					.map(OrderTotalCalculator::lineTotal)
					.reduce(BigDecimal.ZERO, BigDecimal::add);
			assertThat(total).as("sum of line totals of run %d", run).isEqualByComparingTo(sumOfLineTotals);
		}
	}

	@Test
	void doesNotModifyTheInputLines() {
		List<PricedLine> lines = List.of(line("1.50", "49.99"));

		OrderTotalCalculator.total(lines);

		assertThat(lines).containsExactly(line("1.50", "49.99"));
	}

	@Test
	void rejectsNullLine() {
		assertThatThrownBy(() -> OrderTotalCalculator.lineTotal(null))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void rejectsNullLineCollection() {
		assertThatThrownBy(() -> OrderTotalCalculator.total(null))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void rejectsNullElementInLineCollection() {
		List<PricedLine> lines = new ArrayList<>();
		lines.add(line("1", "10.00"));
		lines.add(null);

		assertThatThrownBy(() -> OrderTotalCalculator.total(lines))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void outstandingEqualsTotalWhenNothingIsPaid() {
		BigDecimal outstanding = OrderTotalCalculator.outstanding(amount("262.04"), List.of());

		assertThat(outstanding).isEqualByComparingTo("262.04");
		assertThat(outstanding.scale()).isEqualTo(2);
	}

	@Test
	void outstandingIsTheRemainderAfterPartialPayments() {
		BigDecimal outstanding = OrderTotalCalculator.outstanding(amount("262.04"),
				List.of(amount("100.00"), amount("62.04")));

		assertThat(outstanding).isEqualByComparingTo("100.00");
		assertThat(outstanding.scale()).isEqualTo(2);
	}

	@Test
	void outstandingIsZeroWhenFullyPaid() {
		BigDecimal outstanding = OrderTotalCalculator.outstanding(amount("262.04"),
				List.of(amount("200.00"), amount("62.04")));

		assertThat(outstanding).isEqualByComparingTo(BigDecimal.ZERO);
		assertThat(outstanding.scale()).isEqualTo(2);
	}

	@Test
	void outstandingIsNegativeWhenOverpaid() {
		BigDecimal outstanding = OrderTotalCalculator.outstanding(amount("100.00"),
				List.of(amount("80.00"), amount("30.50")));

		assertThat(outstanding).isEqualByComparingTo("-10.50");
		assertThat(outstanding.scale()).isEqualTo(2);
	}

	@Test
	void outstandingOfAZeroTotalWithoutPaymentsIsZero() {
		BigDecimal outstanding = OrderTotalCalculator.outstanding(Money.ZERO, List.of());

		assertThat(outstanding).isEqualByComparingTo(BigDecimal.ZERO);
		assertThat(outstanding.scale()).isEqualTo(2);
	}

	@Test
	void outstandingScalesInputsToTwoDecimals() {
		BigDecimal outstanding = OrderTotalCalculator.outstanding(amount("10"), List.of(amount("2.5")));

		assertThat(outstanding).isEqualByComparingTo("7.50");
		assertThat(outstanding.scale()).isEqualTo(2);
	}

	@Test
	void outstandingRejectsNullTotal() {
		assertThatThrownBy(() -> OrderTotalCalculator.outstanding(null, List.of()))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void outstandingRejectsNegativeTotal() {
		assertThatThrownBy(() -> OrderTotalCalculator.outstanding(amount("-0.01"), List.of()))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void outstandingRejectsNullPaymentCollection() {
		assertThatThrownBy(() -> OrderTotalCalculator.outstanding(amount("10.00"), null))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void outstandingRejectsNullPayment() {
		List<BigDecimal> payments = new ArrayList<>();
		payments.add(null);

		assertThatThrownBy(() -> OrderTotalCalculator.outstanding(amount("10.00"), payments))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void outstandingRejectsNegativePayment() {
		assertThatThrownBy(() -> OrderTotalCalculator.outstanding(amount("10.00"), List.of(amount("-1.00"))))
				.isInstanceOf(IllegalArgumentException.class);
	}

}
