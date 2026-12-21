package com.epam.carrepair.domain.money;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MoneyTest {

	@Test
	void zeroHasScaleTwo() {
		assertThat(Money.ZERO).isEqualByComparingTo(BigDecimal.ZERO);
		assertThat(Money.ZERO.scale()).isEqualTo(2);
	}

	@Test
	void scalesToTwoDecimals() {
		assertThat(Money.scale(new BigDecimal("5"))).isEqualByComparingTo("5.00");
		assertThat(Money.scale(new BigDecimal("5")).scale()).isEqualTo(2);
		assertThat(Money.scale(new BigDecimal("5.1234500")).scale()).isEqualTo(2);
	}

	@Test
	void roundsHalfUp() {
		assertThat(Money.scale(new BigDecimal("0.005"))).isEqualByComparingTo("0.01");
		assertThat(Money.scale(new BigDecimal("0.004"))).isEqualByComparingTo("0.00");
		assertThat(Money.scale(new BigDecimal("1.015"))).isEqualByComparingTo("1.02");
		assertThat(Money.scale(new BigDecimal("2.675"))).isEqualByComparingTo("2.68");
		assertThat(Money.scale(new BigDecimal("-0.005"))).isEqualByComparingTo("-0.01");
	}

	@Test
	void scaleKeepsNegativeAmounts() {
		assertThat(Money.scale(new BigDecimal("-10.5"))).isEqualByComparingTo("-10.50");
	}

	@Test
	void scaleRejectsNull() {
		assertThatThrownBy(() -> Money.scale(null)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void scaleNonNegativeAcceptsZeroAndPositiveAmounts() {
		assertThat(Money.scaleNonNegative(BigDecimal.ZERO)).isEqualByComparingTo("0.00");
		assertThat(Money.scaleNonNegative(new BigDecimal("19.995"))).isEqualByComparingTo("20.00");
		assertThat(Money.scaleNonNegative(new BigDecimal("19.995")).scale()).isEqualTo(2);
	}

	@Test
	void scaleNonNegativeRejectsNegativeAmountEvenWhenItRoundsToZero() {
		assertThatThrownBy(() -> Money.scaleNonNegative(new BigDecimal("-0.001")))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> Money.scaleNonNegative(new BigDecimal("-5.00")))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void scaleNonNegativeRejectsNull() {
		assertThatThrownBy(() -> Money.scaleNonNegative(null)).isInstanceOf(IllegalArgumentException.class);
	}

}
