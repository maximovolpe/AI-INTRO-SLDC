package com.epam.carrepair.domain.money;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PricedLineTest {

	@Test
	void keepsQuantityAndUnitPrice() {
		PricedLine line = new PricedLine(new BigDecimal("1.50"), new BigDecimal("49.99"));

		assertThat(line.quantity()).isEqualByComparingTo("1.50");
		assertThat(line.unitPrice()).isEqualByComparingTo("49.99");
	}

	@Test
	void acceptsZeroUnitPrice() {
		PricedLine line = new PricedLine(BigDecimal.ONE, BigDecimal.ZERO);

		assertThat(line.unitPrice()).isEqualByComparingTo(BigDecimal.ZERO);
	}

	@Test
	void rejectsNullQuantity() {
		assertThatThrownBy(() -> new PricedLine(null, BigDecimal.ONE))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void rejectsZeroQuantity() {
		assertThatThrownBy(() -> new PricedLine(BigDecimal.ZERO, BigDecimal.ONE))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void rejectsNegativeQuantity() {
		assertThatThrownBy(() -> new PricedLine(new BigDecimal("-1"), BigDecimal.ONE))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void rejectsNullUnitPrice() {
		assertThatThrownBy(() -> new PricedLine(BigDecimal.ONE, null))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void rejectsNegativeUnitPrice() {
		assertThatThrownBy(() -> new PricedLine(BigDecimal.ONE, new BigDecimal("-0.01")))
				.isInstanceOf(IllegalArgumentException.class);
	}

}
