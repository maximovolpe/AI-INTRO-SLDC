package com.epam.carrepair.entity;

import java.time.Instant;

import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CustomerTest {

	private static final Instant LATER = TestData.NOW.plusSeconds(3600);

	@Test
	void normalisesThePhoneWhenCreated() {
		Customer customer = TestData.customer().phone("+34 (600) 111-222").build();

		assertThat(customer.getPhone()).isEqualTo("+34600111222");
	}

	@Test
	void normalisesThePhoneWhenChanged() {
		Customer customer = TestData.customer().build();

		customer.setPhone(" 600 111 333 ");

		assertThat(customer.getPhone()).isEqualTo("600111333");
	}

	@Test
	void startsLiveWithTheGivenCreationTime() {
		Customer customer = TestData.customer().build();

		assertThat(customer.isDeleted()).isFalse();
		assertThat(customer.getDeletedAt()).isNull();
		assertThat(customer.getCreatedAt()).isEqualTo(TestData.NOW);
	}

	@Test
	void marksDeletedWithTheDeletionTime() {
		Customer customer = TestData.customer().build();

		customer.markDeleted(LATER);

		assertThat(customer.isDeleted()).isTrue();
		assertThat(customer.getDeletedAt()).isEqualTo(LATER);
	}

	@Test
	void keepsTheFirstDeletionTimeWhenDeletedTwice() {
		Customer customer = TestData.customer().build();
		customer.markDeleted(LATER);

		customer.markDeleted(LATER.plusSeconds(60));

		assertThat(customer.getDeletedAt()).isEqualTo(LATER);
	}

	@Test
	void rejectsMissingRequiredValues() {
		assertThatThrownBy(() -> new Customer(null, "600111222", null, TestData.NOW))
				.isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> new Customer("Alice", null, null, TestData.NOW))
				.isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> new Customer("Alice", "600111222", null, null))
				.isInstanceOf(NullPointerException.class);
	}

}
